package app.kaid.core

/**
 * What calls cost, in US dollars, reckoned from their tokens at the prices of their models ([ImageModel.price]), and how many calls it is.
 * The prices are today's: a call of a model whose price changed is reckoned at the new one.
 */
public data class Cost(val dollars: Double = 0.0, val calls: Int = 0) {
    public operator fun plus(other: Cost): Cost = Cost(dollars + other.dollars, calls + other.calls)

    public companion object {
        public val None: Cost = Cost()
    }
}

/** What this call cost; nothing for a model that KaID does not know, whose price it cannot tell. */
public val CallUsage.cost: Cost
    get() {
        val price = ImageModels.find(model)?.price ?: return Cost.None
        return Cost((input * price.input + textOutput * price.textOutput + imageOutput * price.imageOutput) / 1_000_000, 1)
    }

/** What the calls of this turn cost. */
public val Turn.cost: Cost get() = calls.sum()

/** What the calls of this frame cost, its versions together. */
public val Frame.cost: Cost get() = calls.sum()

/** What the calls of this node's turns and frames cost, without the nodes under it. */
public val Node.ownCost: Cost get() = turns.sumOf { it.cost } + frames.sumOf { it.cost }

/** What the calls of [id] and of every node under it cost: a discussion's whole tree, from its root. */
public fun Project.cost(id: NodeId): Cost = subtree(id).sumOf { it.ownCost }

/** What every call of the project cost. */
public fun Project.cost(): Cost = nodes.sumOf { it.ownCost }

/** The call of this turn or frame that gave [image], null when none is known (a project of a KaID that did not keep its calls, a copy). */
public fun List<CallUsage>.callOf(image: ImageId): CallUsage? = firstOrNull { image in it.images }

private fun List<CallUsage>.sum(): Cost = fold(Cost.None) { total, call -> total + call.cost }

private inline fun <T> List<T>.sumOf(cost: (T) -> Cost): Cost = fold(Cost.None) { total, item -> total + cost(item) }

/** The usage of a call to [model] that gave [images]. */
public fun app.kaid.core.gemini.TokenUsage.of(model: String, images: List<ImageId>): CallUsage =
    CallUsage(model, input, textOutput, imageOutput, images)
