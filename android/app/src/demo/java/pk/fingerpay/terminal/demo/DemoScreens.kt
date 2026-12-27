package pk.fingerpay.terminal.demo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import pk.fingerpay.terminal.data.DemoWallet
import pk.fingerpay.terminal.ui.components.Coin
import pk.fingerpay.terminal.ui.components.Glyph
import pk.fingerpay.terminal.ui.components.Icon
import pk.fingerpay.terminal.ui.screens.*
import pk.fingerpay.terminal.ui.theme.Fp
import pk.fingerpay.terminal.ui.theme.Type
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun DemoApp(vm: DemoViewModel, checkReader: () -> Reader, askForThumb: (amount: String, shop: String) -> Unit, openThumbSettings: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    var reader by remember { mutableStateOf(checkReader()) }
    LifecycleResumeEffect(Unit) { reader = checkReader(); onPauseOrDispose { } }

    // Live, two phones: ask the server for news every 3 seconds, only while the screen is in front.
    val polling = !s.setup && (s.stage is Stage.Approval || (s.mode == Mode.Customer && s.stage == Stage.Idle))
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(polling) { if (polling) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { vm.poll(); delay(3000) } } }

    BackHandler(s.setup && s.ready) { vm.openSetup(false) }
    BackHandler(!s.setup && s.stage != Stage.Idle && s.stage !is Stage.Paying) { vm.newSale() }

    Box(Modifier.fillMaxSize().background(Fp.paper)) {
        if (s.loading) return@Box Coin(Modifier.align(Alignment.Center).size(56.dp), color = Fp.ink)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp, 12.dp)) {
            if (s.setup) return@Column Setup(s, reader, vm, openThumbSettings)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Coin(Modifier.size(28.dp), color = Fp.ink)
                Column(Modifier.weight(1f)) {
                    Text("FingerPay Demo", style = Type.lead, color = Fp.ink)
                    Text("Demo money, no cash value", style = Type.label, color = Fp.ink2)
                }
                QuietButton(when (s.mode) { Mode.Practice -> "Practice"; else -> "Live" }, description = "Change demo type, now ${s.mode.title}", enabled = s.stage !is Stage.Paying) { vm.openSetup(true) }
            }
            if (s.offline) Column(Modifier.padding(top = 12.dp).fillMaxWidth().background(Fp.paper2, RoundedCornerShape(20.dp)).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("No internet. You can carry on with made-up shoppers.", style = Type.body, color = Fp.ink)
                QuietButton("Use offline practice", Modifier.fillMaxWidth()) { vm.goPractice() }
            }
            s.notice?.let { Text(it, style = Type.body, color = Cards.error, modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
            AnimatedContent(s, Modifier.weight(1f), contentKey = { it.stage::class to it.asked?.id }, transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(initialScale = .98f, animationSpec = tween(220))) togetherWith fadeOut(tween(140))
            }, label = "stage") { now ->
                Column(Modifier.fillMaxSize().padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    val asked = now.asked
                    when (val stage = now.stage) {
                        Stage.Idle -> when {
                            now.mode != Mode.Customer -> Charge(now, vm)
                            asked != null -> PlaceThumb(asked.amount, asked.party.name, reader, askForThumb, openThumbSettings, "Decline", vm::decline) {
                                now.payer?.let { Text("You have PKR ${pkr(it.balance)}", style = Type.body, color = Fp.ink2) }
                            }
                            else -> Waiting("Waiting for a charge.", "When the shop charges you, it shows up here in a few seconds.", now.payer?.let { "You have PKR ${pkr(it.balance)}" })
                        }
                        is Stage.Thumb -> PlaceThumb(stage.amount, now.shopName, reader, askForThumb, openThumbSettings, "Cancel", vm::newSale) {
                            if (now.mode == Mode.Practice) {
                                Text("Who is paying? (made up)", style = Type.label, color = Fp.ink2)
                                Segments(now.pretend.map { it.name }, now.picked, vm::pick)
                                Text("Balance PKR ${pkr(now.pretend[now.picked].balance)}", style = Type.body, color = Fp.ink2)
                            } else now.payer?.let { Text("${nameOf(it)} pays. Balance PKR ${pkr(it.balance)}", style = Type.body, color = Fp.ink2) }
                        }
                        is Stage.Approval -> {
                            Waiting("PKR ${pkr(stage.amount)}", "Ask ${now.customer?.name} to open FingerPay Demo on their phone and place their thumb.", null, Modifier.weight(1f))
                            QuietButton("Cancel this charge", Modifier.fillMaxWidth()) { vm.newSale() }
                        }
                        is Stage.Paying -> Waiting("PKR ${pkr(stage.amount)}", if (now.mode == Mode.Shop) "Sending the charge…" else "Moving the money…", null)
                        is Stage.Paid -> Paid(stage, if (now.mode == Mode.Customer) "Done" else "New sale", vm::newSale)
                        is Stage.Refused -> {
                            Spacer(Modifier.weight(1f))
                            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Title(stage.title)
                                Text(stage.detail, style = Type.lead, color = Fp.ink2)
                                Text("PKR ${pkr(stage.amount)}", style = Type.title, color = Fp.ink)
                            }
                            Spacer(Modifier.weight(1f))
                            MainButton("Try again") { vm.retry() }
                            if (stage.offline) QuietButton("Use offline practice", Modifier.fillMaxWidth()) { vm.goPractice() }
                            QuietButton(if (now.mode == Mode.Customer) "Back" else "New sale", Modifier.fillMaxWidth()) { vm.newSale() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Charge(s: DemoState, vm: DemoViewModel) {
    Text(s.shopName + if (s.mode == Mode.Shop) ", charging ${s.customer?.name.orEmpty()}" else "", style = Type.body, color = Fp.ink2)
    Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text("PKR ", style = Type.display, color = Fp.ink2, modifier = Modifier.alignByBaseline())
        Text(s.entry.ifEmpty { "0" }, style = Type.amount.copy(fontFeatureSettings = "tnum"), color = if (s.entry.isEmpty()) Fp.ink3 else Fp.ink, maxLines = 1, modifier = Modifier.alignByBaseline())
    }
    Spacer(Modifier.weight(1f))
    AmountKeys(s.entry, vm::type)
    val ok = money(s.entry).signum() > 0 && s.ready
    MainButton(if (ok) "Charge PKR ${pkr(s.entry)}" else "Enter an amount", ok) { vm.charge() }
}

/** The coin's ridges ripple outward, like a press on glass. */
@Composable
private fun Ripple(modifier: Modifier) {
    val wave by rememberInfiniteTransition(label = "wave").animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "w")
    Coin(modifier, color = Fp.ink, ridgeAlpha = { i -> .35f + .65f * ((sin(wave * 6.2832f - i * .9f) + 1f) / 2f) })
}

@Composable
private fun ColumnScope.PlaceThumb(
    amount: String, shop: String, reader: Reader, ask: (String, String) -> Unit, openSettings: () -> Unit,
    leave: String, onLeave: () -> Unit, payer: @Composable ColumnScope.() -> Unit,
) {
    Text("Pay $shop", style = Type.body, color = Fp.ink2)
    Text("PKR ${pkr(amount)}", style = Type.hero.copy(fontSize = 46.sp), color = Fp.ink, maxLines = 1)
    payer()
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Ripple(Modifier.size(180.dp)) }
    when (reader) {
        Reader.Ready -> MainButton("Place thumb") { ask(pkr(amount), shop) }
        Reader.NoThumbSaved -> { Text("Save the customer's thumb on this phone first.", style = Type.body, color = Fp.ink); MainButton("Open fingerprint settings", onClick = openSettings) }
        Reader.Missing -> Text("This phone has no fingerprint reader the app can use.", style = Type.body, color = Cards.error)
    }
    QuietButton(leave, Modifier.fillMaxWidth(), onClick = onLeave)
}

@Composable
private fun Waiting(title: String, detail: String, foot: String?, modifier: Modifier = Modifier.fillMaxSize()) = Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Ripple(Modifier.size(140.dp))
    Text(title, style = Type.display, color = Fp.ink, textAlign = TextAlign.Center)
    Text(detail, style = Type.lead, color = Fp.ink2, textAlign = TextAlign.Center)
    if (foot != null) Text(foot, style = Type.body, color = Fp.ink)
}

@Composable
private fun ColumnScope.Paid(p: Stage.Paid, next: String, onNext: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val burst = remember { Animatable(0f) }
    LaunchedEffect(Unit) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); burst.animateTo(1f, tween(360)) }
    Spacer(Modifier.weight(1f))
    InkCard(Modifier.fillMaxWidth(), Fp.settle, RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Check, Fp.settleNight, modifier = Modifier.drawBehind {
                    if (burst.value < 1f) repeat(10) { i ->
                        val a = i * .628f; val r = size.width * (.6f + burst.value * .9f)
                        drawCircle(Fp.settleNight.copy(alpha = 1f - burst.value), 2.dp.toPx(), center + Offset(cos(a) * r, sin(a) * r))
                    }
                })
                Text("Paid by thumb", style = Type.lead, fontWeight = FontWeight(500), color = Fp.settleNight)
            }
            Text("PKR ${pkr(p.amount)}", style = Type.hero.copy(fontSize = 44.sp), color = Fp.nightText, maxLines = 1)
            Text("${p.to} has it now.", style = Type.body, color = Fp.nightText)
        }
    }
    Column {
        Fact("From", p.from); Fact("To", p.to); Fact("Fee", "PKR 0.00")
        p.left?.let { Fact("${p.from} has left", "PKR ${pkr(it)}") }
    }
    Spacer(Modifier.weight(1f))
    MainButton(next, onClick = onNext)
}

@Composable
private fun ColumnScope.Setup(s: DemoState, reader: Reader, vm: DemoViewModel, openThumbSettings: () -> Unit) {
    Column(Modifier.weight(1f).imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Title("Set up the demo.")
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Mode.entries.forEach { m ->
                val on = m == s.mode
                Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton) { vm.choose(m) }.border(if (on) 2.dp else 1.dp, if (on) Fp.ink else Fp.rule, RoundedCornerShape(20.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(m.title, style = Type.lead, color = Fp.ink); Text(m.detail, style = Type.body, color = Fp.ink2) }
                    if (on) Icon(Glyph.Check, Fp.ink)
                }
            }
        }
        if (s.mode != Mode.Shop) {
            Text("Thumb", style = Type.title, color = Fp.ink)
            Text(when (reader) {
                Reader.Ready -> "Ready. Any thumb saved in this phone's settings can pay, and any other thumb is refused."
                Reader.NoThumbSaved -> "No thumb is saved on this phone yet. Save the customer's thumb in settings first."
                Reader.Missing -> "This phone has no fingerprint reader the app can use."
            }, style = Type.body, color = if (reader == Reader.Missing) Cards.error else Fp.ink2)
            if (reader != Reader.Missing) QuietButton(if (reader == Reader.Ready) "Save another thumb" else "Open fingerprint settings", Modifier.fillMaxWidth(), onClick = openThumbSettings)
            Text("The phone only tells the app that a saved thumb matched, not whose it is. No fingerprint leaves the phone.", style = Type.label, color = Fp.ink2)
        }
        s.notice?.let { Text(it, style = Type.body, color = Cards.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
        if (s.mode.shop) Account("Shop account", "Sign in with a FingerPay merchant account.", s.shop, s.busy, { e, p -> vm.signIn(Side.Shop, e, p) }) { vm.signOut(Side.Shop) }
        if (s.mode.payer) Account("Customer account", "Sign in with a FingerPay customer account. Its money pays the shop.", s.payer, s.busy, { e, p -> vm.signIn(Side.Payer, e, p) }) { vm.signOut(Side.Payer) }
        if (s.mode == Mode.Shop && s.shop != null) {
            Text("Who will you charge?", style = Type.title, color = Fp.ink)
            val c = s.customer
            if (c != null) { RowLine(Glyph.User, c.name, showTag(c.tag)); QuietButton("Choose someone else", Modifier.fillMaxWidth()) { vm.forgetCustomer() } }
            else {
                var to by remember { mutableStateOf("") }
                SignupField("FingerPay ID, mobile number or email", to, { to = it.take(254) }, KeyboardType.Email, enabled = !s.busy)
                MainButton(if (s.busy) "Looking…" else "Find person", to.isNotBlank() && !s.busy) { vm.findCustomer(to) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    MainButton("Start", s.ready && !s.busy) { vm.openSetup(false) }
}

@Composable
private fun Account(title: String, hint: String, wallet: DemoWallet?, busy: Boolean, onSignIn: (String, String) -> Unit, onSignOut: () -> Unit) {
    Text(title, style = Type.title, color = Fp.ink)
    if (wallet != null) {
        RowLine(Glyph.Check, nameOf(wallet), "Balance PKR ${pkr(wallet.balance)}", credit = true)
        return QuietButton("Sign out", Modifier.fillMaxWidth(), description = "Sign out of ${nameOf(wallet)}", onClick = onSignOut)
    }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Text(hint, style = Type.body, color = Fp.ink2)
    SignupField("Email", email, { email = it }, KeyboardType.Email, enabled = !busy)
    SignupField("Password", password, { password = it }, KeyboardType.Password, secret = true, enabled = !busy)
    MainButton(if (busy) "Please wait…" else "Sign in", email.isNotBlank() && password.isNotEmpty() && !busy) { onSignIn(email, password) }
}
