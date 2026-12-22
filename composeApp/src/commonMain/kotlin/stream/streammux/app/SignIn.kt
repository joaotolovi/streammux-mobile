package stream.streammux.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.DeviceLinkAuthFailure
import com.nuvio.app.core.auth.DeviceLinkAuthRepository
import com.nuvio.app.core.auth.DeviceLinkAuthState
import com.nuvio.app.features.settings.AppBrandWordmark
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val Canvas = Color(0xFF000000)
private val Surface = Color(0xFF0A0A0D)
private val Line = Color(0xFF24242A)
private val TextMain = Color(0xFFF4F4F6)
private val TextMuted = Color(0xFF8B8B97)
private val Accent = Color(0xFF5B43FF)
private val AccentBright = Color(0xFF7867FF)
private val Danger = Color(0xFFFF6B72)
private val Corner = RoundedCornerShape(4.dp)

/** StreamMux works with an account: one press goes to the website, where people are already signed in. */
@Composable
internal fun SignInScreen(modifier: Modifier = Modifier) {
    val link by DeviceLinkAuthRepository.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    // The website shows a button back to the app when it knows the app opened it.
    val address = (link as? DeviceLinkAuthState.Waiting)?.verificationUrl?.let { "$it&app=1" }

    LaunchedEffect(address) {
        if (address != null && address != opened) {
            opened = address
            runCatching { uriHandler.openUri(address) }
        }
    }
    DisposableEffect(Unit) { onDispose(DeviceLinkAuthRepository::cancel) }

    Box(
        modifier = Modifier.background(Canvas).then(modifier).background(Canvas).imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 40.dp),
        ) {
            AppBrandWordmark(modifier = Modifier.height(40.dp), contentDescription = "StreamMux")
            Spacer(Modifier.height(48.dp))
            val waiting = link as? DeviceLinkAuthState.Waiting
            if (waiting != null) {
                Confirming(waiting, onOpen = { runCatching { uriHandler.openUri(address.orEmpty()) } })
            } else {
                Form(link, onCreateAccount = { runCatching { uriHandler.openUri(siteUrl("signup")) } })
            }
        }
    }
}

internal fun siteUrl(page: String) = StreamMuxConfig.LINK_URL.substringBeforeLast('/') + "/$page"

@Composable
private fun ColumnScope.Form(link: DeviceLinkAuthState, onCreateAccount: () -> Unit) {
    val error by AuthRepository.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var entering by remember { mutableStateOf(false) }
    val opening = link is DeviceLinkAuthState.Starting

    fun submit() {
        if (entering || email.isBlank() || password.isEmpty()) return
        focus.clearFocus(force = true)
        entering = true
        scope.launch {
            AuthRepository.signInWithEmail(email.trim(), password)
            entering = false
        }
    }

    Title(stringResource(Res.string.smx_signin_title), stringResource(Res.string.smx_signin_body))
    Spacer(Modifier.height(32.dp))
    ActionButton(
        text = stringResource(if (opening) Res.string.smx_signin_opening else Res.string.smx_signin_site),
        primary = true,
        busy = opening,
        enabled = !entering,
        onClick = {
            focus.clearFocus(force = true)
            AuthRepository.clearError()
            DeviceLinkAuthRepository.start()
        },
    )
    (link as? DeviceLinkAuthState.Failed)?.let {
        Problem(stringResource(if (it.reason == DeviceLinkAuthFailure.Expired) Res.string.smx_signin_expired else Res.string.smx_signin_failed))
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(Line))
        Text(stringResource(Res.string.smx_signin_or), color = TextMuted, fontSize = 13.sp)
        Box(Modifier.weight(1f).height(1.dp).background(Line))
    }
    Field(
        value = email,
        label = stringResource(Res.string.smx_signin_email),
        onValueChange = { email = it; AuthRepository.clearError() },
        options = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
    )
    Spacer(Modifier.height(12.dp))
    Field(
        value = password,
        label = stringResource(Res.string.smx_signin_password),
        onValueChange = { password = it; AuthRepository.clearError() },
        options = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        actions = KeyboardActions(onDone = { submit() }),
        secret = true,
    )
    error?.let { Problem(it) }
    Spacer(Modifier.height(16.dp))
    ActionButton(
        text = stringResource(Res.string.smx_signin_submit),
        primary = false,
        busy = entering,
        enabled = !opening && email.isNotBlank() && password.isNotEmpty(),
        onClick = ::submit,
    )
    Spacer(Modifier.height(20.dp))
    QuietButton(stringResource(Res.string.smx_signin_create), onCreateAccount)
}

@Composable
private fun ColumnScope.Confirming(waiting: DeviceLinkAuthState.Waiting, onOpen: () -> Unit) {
    if (waiting.isCompleting) {
        Title(stringResource(Res.string.smx_signin_entering), null)
        Spacer(Modifier.height(32.dp))
        CircularProgressIndicator(Modifier.size(28.dp), color = AccentBright, strokeWidth = 3.dp)
        return
    }
    Title(stringResource(Res.string.smx_signin_waiting_title), stringResource(Res.string.smx_signin_waiting_body))
    Spacer(Modifier.height(28.dp))
    Text(
        text = waiting.code,
        modifier = Modifier.fillMaxWidth().background(Surface, Corner).border(1.dp, Line, Corner).padding(vertical = 22.dp),
        color = TextMain,
        fontSize = 32.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        letterSpacing = 4.sp,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(20.dp))
    ActionButton(stringResource(Res.string.smx_signin_open_again), primary = true, busy = false, enabled = true, onClick = onOpen)
    Spacer(Modifier.height(12.dp))
    QuietButton(stringResource(Res.string.smx_signin_cancel), DeviceLinkAuthRepository::cancel)
}

@Composable
private fun Title(title: String, body: String?) {
    Text(title, style = MaterialTheme.typography.displayLarge, color = TextMain, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
    if (body != null) {
        Spacer(Modifier.height(12.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = TextMuted, fontSize = 16.sp, lineHeight = 24.sp)
    }
}

@Composable
private fun Problem(text: String) {
    Text(text, Modifier.padding(top = 12.dp), color = Danger, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun ActionButton(text: String, primary: Boolean, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val usable = enabled && !busy
    val ink = if (enabled || busy) TextMain else TextMuted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(Corner)
            .background(if (primary) Accent else Surface)
            .then(if (primary) Modifier else Modifier.border(1.dp, Line, Corner))
            .clickable(enabled = usable, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = ink, strokeWidth = 2.dp)
        Text(text, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuietButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Corner).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun Field(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    options: KeyboardOptions,
    actions: KeyboardActions = KeyboardActions.Default,
    secret: Boolean = false,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextMain, fontSize = 16.sp),
        cursorBrush = SolidColor(AccentBright),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = options,
        keyboardActions = actions,
        decorationBox = { field ->
            Box(
                Modifier.fillMaxWidth().height(54.dp).background(Surface, Corner).border(1.dp, Line, Corner).padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(label, color = TextMuted, fontSize = 16.sp)
                field()
            }
        },
    )
}
