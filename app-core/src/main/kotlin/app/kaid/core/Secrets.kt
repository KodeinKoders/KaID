package app.kaid.core

import org.slf4j.LoggerFactory
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Where the Gemini API key is kept: the system's keychain, never a file of KaID's or of a project.
 *
 * Reads and writes block (the keychain may ask the user for the permission): call them away from the UI thread.
 */
public interface SecretStore {
    /** The key, null when there is none. */
    public fun read(): String?

    /** Keeps [key], instead of the one before. */
    public fun write(key: String)

    /** Forgets the key. */
    public fun delete()

    public companion object {
        /**
         * The keychain of the system that KaID runs on; one in memory where KaID cannot reach one. A KaID that is tried (`-Dkaid.secrets=memory`)
         * keeps its key in memory and never touches the keychain's: with `-Dkaid.keyFile=<file>`, it starts with the key of that file, a line
         * `GEMINI_API_KEY=…`.
         */
        public fun ofSystem(): SecretStore {
            if (System.getProperty("kaid.secrets") == "memory") return MemorySecretStore(System.getProperty("kaid.keyFile")?.let(::readKeyFile))
            val os = System.getProperty("os.name").lowercase()
            if ("mac" in os) {
                try {
                    return MacKeychain()
                } catch (e: Throwable) {
                    LoggerFactory.getLogger(SecretStore::class.java).error("Cannot reach the keychain: the API key is kept until KaID quits", e)
                }
            }
            return MemorySecretStore()
        }
    }
}

/** The key of an env file ([path]): its line `GEMINI_API_KEY=…`; null when it has none or cannot be read. */
public fun readKeyFile(path: String): String? = try {
    java.nio.file.Files.readAllLines(java.nio.file.Paths.get(path))
        .firstOrNull { it.trim().startsWith("GEMINI_API_KEY=") }
        ?.substringAfter('=')?.trim()?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() }
} catch (_: java.io.IOException) {
    null
}

/** A [SecretStore] in memory: the tests', and KaID's where it has no keychain. */
public class MemorySecretStore(private var key: String? = null) : SecretStore {
    override fun read(): String? = key

    override fun write(key: String) {
        this.key = key
    }

    override fun delete() {
        key = null
    }
}

/**
 * The login keychain of macOS, through the functions of `Security.framework` that keep a generic password (service `KaID`, account
 * `gemini-api-key`), called with FFM.
 *
 * These functions are deprecated for the newer `SecItem*`, which need a dictionary of Core Foundation types for each call, and an application
 * signed with a keychain group for the data protection keychain; the older ones still keep an item in the login keychain, which Keychain Access
 * shows, and the item's access list trusts the application that wrote it.
 */
internal class MacKeychain(
    private val service: String = "KaID",
    private val account: String = "gemini-api-key",
) : SecretStore {
    private val linker = Linker.nativeLinker()
    private val security = SymbolLookup.libraryLookup("/System/Library/Frameworks/Security.framework/Security", Arena.global())
    private val coreFoundation = SymbolLookup.libraryLookup("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", Arena.global())

    private fun function(lookup: SymbolLookup, name: String, descriptor: FunctionDescriptor): MethodHandle =
        linker.downcallHandle(lookup.find(name).orElseThrow { UnsatisfiedLinkError(name) }, descriptor)

    private val int = ValueLayout.JAVA_INT
    private val address = ValueLayout.ADDRESS

    private val findGenericPassword = function(
        security,
        "SecKeychainFindGenericPassword",
        FunctionDescriptor.of(int, address, int, address, int, address, address, address, address),
    )
    private val addGenericPassword = function(
        security,
        "SecKeychainAddGenericPassword",
        FunctionDescriptor.of(int, address, int, address, int, address, int, address, address),
    )
    private val modifyAttributesAndData = function(
        security,
        "SecKeychainItemModifyAttributesAndData",
        FunctionDescriptor.of(int, address, address, int, address),
    )
    private val itemDelete = function(security, "SecKeychainItemDelete", FunctionDescriptor.of(int, address))
    private val freeContent = function(security, "SecKeychainItemFreeContent", FunctionDescriptor.of(int, address, address))
    private val release = function(coreFoundation, "CFRelease", FunctionDescriptor.ofVoid(address))

    /** Finds the item, and gives [block] its reference (to release) and its password (to free), or nulls when there is none. */
    private fun <T> find(arena: Arena, withPassword: Boolean, block: (item: MemorySegment?, password: ByteArray?) -> T): T {
        val serviceBytes = arena.allocateFrom(service)
        val accountBytes = arena.allocateFrom(account)
        val length = arena.allocate(int)
        val data = arena.allocate(address)
        val item = arena.allocate(address)
        val status = findGenericPassword.invokeWithArguments(
            MemorySegment.NULL,
            service.toByteArray().size,
            serviceBytes,
            account.toByteArray().size,
            accountBytes,
            if (withPassword) length else MemorySegment.NULL,
            if (withPassword) data else MemorySegment.NULL,
            item,
        ) as Int
        if (status == ERR_ITEM_NOT_FOUND) return block(null, null)
        check(status == 0) { "SecKeychainFindGenericPassword: $status" }
        val itemRef = item.get(address, 0)
        var password: ByteArray? = null
        if (withPassword) {
            val bytes = data.get(address, 0).reinterpret(length.get(int, 0).toLong())
            password = bytes.toArray(ValueLayout.JAVA_BYTE)
            freeContent.invokeWithArguments(MemorySegment.NULL, data.get(address, 0))
        }
        try {
            return block(itemRef, password)
        } finally {
            release.invokeWithArguments(itemRef)
        }
    }

    @Synchronized
    override fun read(): String? = Arena.ofConfined().use { arena ->
        find(arena, withPassword = true) { _, password -> password?.toString(Charsets.UTF_8) }
    }

    @Synchronized
    override fun write(key: String) {
        Arena.ofConfined().use { arena ->
            val bytes = key.toByteArray(Charsets.UTF_8)
            val password = arena.allocate(bytes.size.toLong().coerceAtLeast(1))
            MemorySegment.copy(bytes, 0, password, ValueLayout.JAVA_BYTE, 0, bytes.size)
            find(arena, withPassword = false) { item, _ ->
                val status = if (item != null) {
                    modifyAttributesAndData.invokeWithArguments(item, MemorySegment.NULL, bytes.size, password) as Int
                } else {
                    addGenericPassword.invokeWithArguments(
                        MemorySegment.NULL,
                        service.toByteArray().size,
                        arena.allocateFrom(service),
                        account.toByteArray().size,
                        arena.allocateFrom(account),
                        bytes.size,
                        password,
                        MemorySegment.NULL,
                    ) as Int
                }
                check(status == 0) { "Cannot write the key in the keychain: $status" }
            }
        }
    }

    @Synchronized
    override fun delete() {
        Arena.ofConfined().use { arena ->
            find(arena, withPassword = false) { item, _ ->
                if (item != null) {
                    val status = itemDelete.invokeWithArguments(item) as Int
                    check(status == 0) { "Cannot delete the key from the keychain: $status" }
                }
            }
        }
    }

    private companion object {
        /** `errSecItemNotFound`. */
        const val ERR_ITEM_NOT_FOUND = -25300
    }
}
