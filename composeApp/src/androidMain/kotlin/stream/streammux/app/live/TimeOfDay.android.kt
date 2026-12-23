package stream.streammux.app.live

import java.text.DateFormat
import java.util.Date

internal actual fun timeOfDay(seconds: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(seconds * 1000))
