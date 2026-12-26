package stream.streammux.app.title

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints

/** A title ready to be set: [name] in one of three sizes, and below it, small, the [rest] of a long one. */
internal data class SetTitle(val name: String, val size: Int, val rest: String? = null)

/** "Harry Potter e a …", "Indiana Jones and the …": a name of two or three words, and then the adventure. */
private val HeroAnd = Regex("^((?:\\p{Lu}[\\p{L}\\p{N}'’.-]+ ){1,2}?\\p{Lu}[\\p{L}\\p{N}'’.-]+) ((?:e|and|y) (?:o|a|os|as|the|el|la|los|las) .+)$")
private val StartsWithArticle = Regex("^(?:O|A|Os|As|The|El|La|Los|Las) ")

/** The dash comes first: in "Missão: Impossível - O Acerto Final" the colon belongs to the name. */
private val Partings = listOf(" - ", " – ", ": ")
private const val SMALLEST = 2

/**
 * Where a title is parted and how large it is set. Short ones stand in one large line. A longer one is parted where it
 * says so itself, and one that says nothing gets smaller, never losing its end. [lines] counts the lines a text takes at a size.
 */
internal fun setTitle(title: String, lines: (text: String, size: Int) -> Int): SetTitle {
    if (lines(title, 0) == 1) return SetTitle(title, 0)
    HeroAnd.find(title)?.takeIf { !StartsWithArticle.containsMatchIn(title) && lines(it.groupValues[1], 0) == 1 }
        ?.let { return SetTitle(it.groupValues[1], 0, it.groupValues[2]) }
    for (parting in Partings) {
        val name = title.substringBefore(parting, "").trim()
        val rest = title.substringAfter(parting, "").trim()
        if (name.length < 3 || rest.isEmpty() || name.endsWith(" ou") || name.endsWith(" or") || name.endsWith(" o")) continue
        (0..SMALLEST).firstOrNull { lines(name, it) == 1 }?.let { return SetTitle(name, it, rest) }
    }
    return SetTitle(title, (1..SMALLEST).firstOrNull { lines(title, it) <= 2 } ?: SMALLEST)
}


/** The name of a title that has no lettering of its own. [styles] are the three sizes, the largest first. */
@Composable
internal fun TitleName(title: String, styles: List<TextStyle>, small: TextStyle, color: Color, restColor: Color, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        // Lines of about the same length, so that no word is left alone in the last one.
        val names = styles.map { it.copy(lineBreak = LineBreak.Heading) }
        val set = remember(title, room, names) {
            setTitle(title) { text, size -> measurer.measure(text, names[size], constraints = Constraints(maxWidth = room)).lineCount }
        }
        Column(Modifier.fillMaxWidth()) {
            Text(
                set.name, Modifier.fillMaxWidth(), style = names[set.size], color = color, textAlign = align, overflow = TextOverflow.Ellipsis,
                maxLines = if (set.rest != null) 1 else if (set.size == SMALLEST) 3 else 2,
            )
            set.rest?.let { Text(it, Modifier.fillMaxWidth(), style = small.copy(lineBreak = LineBreak.Heading), color = restColor, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}
