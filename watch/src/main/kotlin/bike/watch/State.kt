package bike.watch

import bike.dial.DialModel

/** The dial, plus what only the watch knows. Written by the service, read by the activity. */
object State : DialModel() {
    var onUse: () -> Unit = {}
    var onAsk: (String) -> Unit = {}   // the button wants something from the phone
    var link = "starting"
    var counter = 0L
    var tempC = 0.0
    var resumed = false
    var focused = false
    var asleep = false               // bike off and nobody looking: no link, no sensors, screen may go dark
}
