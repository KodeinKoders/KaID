package app.kaid.core

import org.slf4j.LoggerFactory
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.MemoryLayout
import java.lang.foreign.StructLayout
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
            try {
                when {
                    "mac" in os -> return MacKeychain()
                    "win" in os -> return WindowsCredentials()
                    "linux" in os -> return LinuxSecretService()
                }
            } catch (e: Throwable) {
                LoggerFactory.getLogger(SecretStore::class.java).error("Cannot reach the keychain: the API key is kept until KaID quits", e)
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

/**
 * The Credential Manager of Windows (its Windows Credentials, which the Control Panel shows): a generic credential of the user, `KaID/gemini-api-key`,
 * kept on this machine (not roaming with the profile), through `advapi32`'s `CredReadW`, `CredWriteW` and `CredDeleteW`, called with FFM. The key is
 * the credential's blob, in UTF-8.
 */
internal class WindowsCredentials(private val target: String = "KaID/gemini-api-key") : SecretStore {
    private val linker = Linker.nativeLinker()
    private val advapi32 = SymbolLookup.libraryLookup("Advapi32", Arena.global())

    /** What the calls leave in `GetLastError`, which the JVM may change before it can be read otherwise. */
    private val lastError = Linker.Option.captureCallState("GetLastError")
    private val callState = Linker.Option.captureStateLayout()
    private val lastErrorHandle = callState.varHandle(MemoryLayout.PathElement.groupElement("GetLastError"))

    private fun function(name: String, descriptor: FunctionDescriptor, vararg options: Linker.Option): MethodHandle =
        linker.downcallHandle(advapi32.find(name).orElseThrow { UnsatisfiedLinkError(name) }, descriptor, *options)

    private val int = ValueLayout.JAVA_INT
    private val address = ValueLayout.ADDRESS

    private val credRead = function("CredReadW", FunctionDescriptor.of(int, address, int, int, address), lastError)
    private val credWrite = function("CredWriteW", FunctionDescriptor.of(int, address, int), lastError)
    private val credDelete = function("CredDeleteW", FunctionDescriptor.of(int, address, int, int), lastError)
    private val credFree = function("CredFree", FunctionDescriptor.ofVoid(address))

    /** `CREDENTIALW`, as the 64-bit Windows lays it out (x64 and ARM64 alike). */
    private val credential: StructLayout = MemoryLayout.structLayout(
        int.withName("Flags"),
        int.withName("Type"),
        address.withName("TargetName"),
        address.withName("Comment"),
        ValueLayout.JAVA_LONG.withName("LastWritten"),
        int.withName("CredentialBlobSize"),
        MemoryLayout.paddingLayout(4),
        address.withName("CredentialBlob"),
        int.withName("Persist"),
        int.withName("AttributeCount"),
        address.withName("Attributes"),
        address.withName("TargetAlias"),
        address.withName("UserName"),
    )

    private fun offset(name: String): Long = credential.byteOffset(MemoryLayout.PathElement.groupElement(name))

    private fun wide(arena: Arena, text: String): MemorySegment = arena.allocateFrom(text, Charsets.UTF_16LE)

    @Synchronized
    override fun read(): String? = Arena.ofConfined().use { arena ->
        val state = arena.allocate(callState)
        val pointer = arena.allocate(address)
        val ok = credRead.invokeWithArguments(state, wide(arena, target), CRED_TYPE_GENERIC, 0, pointer) as Int
        if (ok == 0) {
            val error = lastErrorHandle.get(state, 0L) as Int
            if (error == ERROR_NOT_FOUND) return null
            error("CredReadW: $error")
        }
        val found = pointer.get(address, 0).reinterpret(credential.byteSize())
        try {
            val size = found.get(int, offset("CredentialBlobSize"))
            if (size == 0) return null
            found.get(address, offset("CredentialBlob")).reinterpret(size.toLong()).toArray(ValueLayout.JAVA_BYTE).toString(Charsets.UTF_8)
        } finally {
            credFree.invokeWithArguments(found)
        }
    }

    @Synchronized
    override fun write(key: String) {
        Arena.ofConfined().use { arena ->
            val bytes = key.toByteArray(Charsets.UTF_8)
            val blob = arena.allocate(bytes.size.toLong().coerceAtLeast(1))
            MemorySegment.copy(bytes, 0, blob, ValueLayout.JAVA_BYTE, 0, bytes.size)
            val written = arena.allocate(credential)
            written.set(int, offset("Type"), CRED_TYPE_GENERIC)
            written.set(address, offset("TargetName"), wide(arena, target))
            written.set(int, offset("CredentialBlobSize"), bytes.size)
            written.set(address, offset("CredentialBlob"), blob)
            written.set(int, offset("Persist"), CRED_PERSIST_LOCAL_MACHINE)
            written.set(address, offset("UserName"), wide(arena, "KaID"))
            val state = arena.allocate(callState)
            val ok = credWrite.invokeWithArguments(state, written, 0) as Int
            check(ok != 0) { "Cannot write the key in the Credential Manager: ${lastErrorHandle.get(state, 0L)}" }
        }
    }

    @Synchronized
    override fun delete() {
        Arena.ofConfined().use { arena ->
            val state = arena.allocate(callState)
            val ok = credDelete.invokeWithArguments(state, wide(arena, target), CRED_TYPE_GENERIC, 0) as Int
            if (ok == 0) {
                val error = lastErrorHandle.get(state, 0L) as Int
                check(error == ERROR_NOT_FOUND) { "Cannot delete the key from the Credential Manager: $error" }
            }
        }
    }

    private companion object {
        const val CRED_TYPE_GENERIC = 1
        const val CRED_PERSIST_LOCAL_MACHINE = 2
        const val ERROR_NOT_FOUND = 1168
    }
}

/**
 * The keyring of the Linux desktop, through the Secret Service of freedesktop.org (GNOME Keyring, KWallet, KeePassXC…), asked by libsecret, whose
 * `secret_password_*_sync` functions are called with FFM: a password of the default collection (the login keyring), labelled `KaID`, found by its
 * schema `app.kaid.ApiKey` and its attribute `account` (`gemini-api-key`). Neither KaSH nor KaTTY keeps a secret: this one is KaID's own.
 *
 * libsecret talks to the service over the session bus, and asks the desktop to unlock the collection when it is locked (a dialog of the desktop,
 * which the call waits for). Without libsecret, the store cannot be made, and [SecretStore.ofSystem] keeps the key in memory; without a service, each
 * call fails with libsecret's message. [collection] is where the key is written, the default one (null) for KaID; a test writes in `session`, which
 * the service keeps in memory and never asks about (the default one of a keyring just made asks the desktop for a password).
 */
internal class LinuxSecretService(
    private val schemaName: String = "app.kaid.ApiKey",
    private val account: String = "gemini-api-key",
    private val collection: String? = null,
) : SecretStore {
    private val linker = Linker.nativeLinker()
    private val libsecret = SymbolLookup.libraryLookup("libsecret-1.so.0", Arena.global())
    private val glib = SymbolLookup.libraryLookup("libglib-2.0.so.0", Arena.global())

    private val int = ValueLayout.JAVA_INT
    private val address = ValueLayout.ADDRESS

    private fun function(lookup: SymbolLookup, name: String, descriptor: FunctionDescriptor, vararg options: Linker.Option): MethodHandle =
        linker.downcallHandle(lookup.find(name).orElseThrow { UnsatisfiedLinkError(name) }, descriptor, *options)

    // The functions end with the pairs of attributes' names and values, then NULL: variadic arguments, which FFM has to be told of.
    private val store = function(
        libsecret, "secret_password_store_sync",
        FunctionDescriptor.of(int, address, address, address, address, address, address, address, address, address),
        Linker.Option.firstVariadicArg(6),
    )
    private val lookup = function(
        libsecret, "secret_password_lookup_sync",
        FunctionDescriptor.of(address, address, address, address, address, address, address),
        Linker.Option.firstVariadicArg(3),
    )
    private val clear = function(
        libsecret, "secret_password_clear_sync",
        FunctionDescriptor.of(int, address, address, address, address, address, address),
        Linker.Option.firstVariadicArg(3),
    )
    private val passwordFree = function(libsecret, "secret_password_free", FunctionDescriptor.ofVoid(address))
    private val errorFree = function(glib, "g_error_free", FunctionDescriptor.ofVoid(address))

    /** `SecretSchemaAttribute`: a name and its type. */
    private val attribute: StructLayout = MemoryLayout.structLayout(address.withName("name"), int.withName("type"), MemoryLayout.paddingLayout(4))

    /** `SecretSchema` of 64-bit Linux: its name, flags, 32 attributes (the first ones used, then a null name), and what libsecret keeps for itself. */
    private val schemaLayout: StructLayout = MemoryLayout.structLayout(
        address.withName("name"),
        int.withName("flags"),
        MemoryLayout.paddingLayout(4),
        MemoryLayout.sequenceLayout(32, attribute).withName("attributes"),
        int.withName("reserved"),
        MemoryLayout.paddingLayout(4),
        MemoryLayout.sequenceLayout(7, address).withName("reserved1to7"),
    )

    /** The schema, made once and kept as long as the process (libsecret may keep its address). */
    private val schema: MemorySegment = Arena.global().let { arena ->
        arena.allocate(schemaLayout).apply {
            set(address, 0, arena.allocateFrom(schemaName))
            set(int, 8, SECRET_SCHEMA_NONE)
            val attributes = schemaLayout.byteOffset(MemoryLayout.PathElement.groupElement("attributes"))
            set(address, attributes, arena.allocateFrom(ATTRIBUTE))
            set(int, attributes + 8, SECRET_SCHEMA_ATTRIBUTE_STRING)
        }
    }

    /** Throws the `GError` that a call left in [error], freed, when it left one. */
    private fun throwIfError(error: MemorySegment, call: String) {
        val found = error.get(address, 0)
        if (found == MemorySegment.NULL) return
        // `GError`: a quark and a code (two 32-bit integers), then the message.
        val message = found.reinterpret(16).get(address, 8).reinterpret(Long.MAX_VALUE).getString(0)
        errorFree.invokeWithArguments(found)
        error("$call: $message")
    }

    @Synchronized
    override fun read(): String? = Arena.ofConfined().use { arena ->
        val error = arena.allocate(address)
        val password = lookup.invokeWithArguments(
            schema, MemorySegment.NULL, error, arena.allocateFrom(ATTRIBUTE), arena.allocateFrom(account), MemorySegment.NULL,
        ) as MemorySegment
        throwIfError(error, "secret_password_lookup_sync")
        if (password == MemorySegment.NULL) return null
        try {
            password.reinterpret(Long.MAX_VALUE).getString(0).takeIf { it.isNotEmpty() }
        } finally {
            passwordFree.invokeWithArguments(password)
        }
    }

    @Synchronized
    override fun write(key: String) {
        Arena.ofConfined().use { arena ->
            val error = arena.allocate(address)
            val where = collection?.let(arena::allocateFrom) ?: MemorySegment.NULL
            val ok = store.invokeWithArguments(
                schema, where, arena.allocateFrom("KaID"), arena.allocateFrom(key), MemorySegment.NULL, error,
                arena.allocateFrom(ATTRIBUTE), arena.allocateFrom(account), MemorySegment.NULL,
            ) as Int
            throwIfError(error, "Cannot write the key in the keyring")
            check(ok != 0) { "Cannot write the key in the keyring" }
        }
    }

    @Synchronized
    override fun delete() {
        Arena.ofConfined().use { arena ->
            val error = arena.allocate(address)
            // False without an error when there was nothing to delete.
            clear.invokeWithArguments(schema, MemorySegment.NULL, error, arena.allocateFrom(ATTRIBUTE), arena.allocateFrom(account), MemorySegment.NULL)
            throwIfError(error, "Cannot delete the key from the keyring")
        }
    }

    private companion object {
        const val ATTRIBUTE = "account"
        const val SECRET_SCHEMA_NONE = 0
        const val SECRET_SCHEMA_ATTRIBUTE_STRING = 0
    }
}
