package dev.caraalink.aa

/**
 * AA has no mid-session resolution/DPI renegotiation (CONFIRMED -- see
 * claude/roadmap.md's updated research notes citing mrmees/open-android-auto's
 * own protocol docs): changing resolution, orientation, frame rate or DPI
 * requires tearing the session down and reconnecting. [CarSession] sets
 * [onVideoSettingsChanged] while an AA session is active and clears it when
 * not, so [dev.caraalink.settings.SettingsActivity] can trigger an automatic
 * reconnect without either side needing a direct reference to the other
 * (there's no app-wide singleton for the active `CarSession`).
 */
object AaReconnectBus {
    @Volatile
    var onVideoSettingsChanged: (() -> Unit)? = null

    /**
     * The split settled on a new pane size, or was closed (reported as 0,0). AA cannot renegotiate
     * resolution mid-session, so the active session reconnects exactly once per settled layout.
     *
     * [visible] is false when the pane exists but is too small to show Android Auto in -- entering
     * "web full screen" drives the split to 0 and leaves AA a single pixel wide. Negotiating for
     * that told the phone to lay itself out for a sliver, and the session then died and looped.
     */
    @Volatile
    var onSplitSettled: ((width: Int, height: Int, visible: Boolean) -> Unit)? = null
}
