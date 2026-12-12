# AA Bridge 1.5.5

The TV pane kept coming back on its own. Two causes, both in how a pane is closed.

## Android Auto's transport pause closed the pane

`MediaSession.onPause()` and `onStop()` were wired to close the web pane. Those callbacks are about
**audio**, and Android Auto sends them while it is reconnecting — so every reconnect closed the TV
panel, and the next refresh opened it again. Nothing about the car's screen should follow an audio
transport command; those callbacks now do nothing.

## A closed pane stayed closable only for 15 seconds

Android Auto asks for a media app's list on every refresh and after every reconnect. The previous
rule only suppressed reopening for 15 seconds, so a refresh a minute later brought TV back by itself.

Closing the pane is now final for the rest of the car session: no automatic reopening. It can still
be opened deliberately, from the dock or by tapping the item in Android Auto, so nothing becomes
unreachable. A new car session starts with a clean slate.
