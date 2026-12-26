package radio.yl3ask.ft8yl

/**
 * The Decode list as published: committed rows, oldest first, and the current slot's early decodes.
 * Equality is identity, so republishing after rows changed in place (a location lookup) still renders.
 */
class DecodeRows(@JvmField val committed: List<Ft8Message>, @JvmField val early: List<Ft8Message>) {
    /** Committed rows followed by early ones, as the Decode screen lists them. */
    fun shown(): List<Ft8Message> = committed + early

    /** The rows of [shown] for stations we could call, and those that involve us or a followed station. */
    fun callable(): List<Ft8Message> = shown().filter(CallingCommands::inCallableView)

    /** The rows of the view chosen on Decode, All or Callable. The map's list follows it too. */
    fun chosen(): List<Ft8Message> = if (AppContext.layout().callableOnly) callable() else shown()
}
