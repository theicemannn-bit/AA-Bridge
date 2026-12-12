package dev.caraalink.web

/**
 * The only wire between the Android Auto media entries and the presentation that is actually
 * on the car's screen. Both live in this process, so a plain object is enough -- no binder, no
 * broadcast, no service connection.
 *
 * Two kinds of request arrive here, and they must not be treated the same:
 *
 * - **explicit** -- the driver tapped the item in Android Auto, or picked an app in the dock.
 * - **automatic** -- Android Auto asked for the media list again. It does that on every refresh,
 *   several times a minute, and on a real unit that reopened the TV pane four times after it had
 *   been closed. An automatic request may not override what is on screen, may not reopen something
 *   that was just dismissed, and may not repeat itself in quick succession.
 */
object WebLauncherBus {

    @Volatile
    private var open: ((WebTarget) -> Unit)? = null

    @Volatile
    private var close: (() -> Unit)? = null

    /** What the presentation is showing right now, so a request can tell it is redundant. */
    @Volatile
    private var showing: (() -> WebTarget?)? = null

    @Volatile
    private var pending: WebTarget? = null

    @Volatile
    private var lastAutoAt = 0L

    fun attach(onOpen: (WebTarget) -> Unit, onClose: () -> Unit, current: () -> WebTarget?) {
        open = onOpen
        close = onClose
        showing = current
        // A new car session starts with a clean slate: the previous session's dismissal does not
        // carry over.
        dismissed = false
        pending?.let {
            pending = null
            onOpen(it)
        }
    }

    fun detach() {
        open = null
        close = null
        showing = null
    }

    /** The driver chose this. Always honoured, including after a dismissal. */
    fun request(target: WebTarget) {
        val handler = open
        if (handler == null) pending = target else handler(target)
    }

    /**
     * Android Auto refreshed its media list. Treated as a hint, never as a command.
     *
     * Once the driver closes the pane, it stays closed for the rest of the car session: Android Auto
     * re-asks for the list on every refresh and after every reconnect, and honouring that any later
     * reopened the TV pane by itself. Explicit requests -- the dock, or tapping the item -- still
     * work, so nothing becomes unreachable.
     */
    fun requestAuto(target: WebTarget) {
        if (dismissed) return
        if (showing?.invoke() != null) return
        val now = System.currentTimeMillis()
        // Bursts of two or three requests arrive within the same second.
        if (now - lastAutoAt < 2_000) return
        lastAutoAt = now
        request(target)
    }

    fun requestClose() {
        close?.invoke()
    }

    /** The pane was dismissed by the driver: no automatic reopening until the next car session. */
    fun noteClosed() {
        dismissed = true
    }

    @Volatile
    private var dismissed = false
}
