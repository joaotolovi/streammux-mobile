package stream.streammux.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.launch_symbol
import org.jetbrains.compose.resources.painterResource

/** Our mark, already on screen from the system's splash, settles and gives way to the app. */
@Composable
internal fun LaunchMark(onFinished: () -> Unit) {
    val finished by rememberUpdatedState(onFinished)
    val scale = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        scale.animateTo(1.06f, tween(450))
        finished()
    }
    Image(
        painter = painterResource(Res.drawable.launch_symbol),
        contentDescription = "StreamMux",
        modifier = Modifier.size(220.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
    )
}
