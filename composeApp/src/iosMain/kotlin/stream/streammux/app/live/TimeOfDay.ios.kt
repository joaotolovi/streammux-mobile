package stream.streammux.app.live

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.dateWithTimeIntervalSince1970

internal actual fun timeOfDay(seconds: Long): String = NSDateFormatter().run {
    dateStyle = NSDateFormatterNoStyle
    timeStyle = NSDateFormatterShortStyle
    stringFromDate(NSDate.dateWithTimeIntervalSince1970(seconds.toDouble()))
}
