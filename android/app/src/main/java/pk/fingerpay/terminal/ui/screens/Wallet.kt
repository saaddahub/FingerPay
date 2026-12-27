package pk.fingerpay.terminal.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pk.fingerpay.terminal.data.Biller
import pk.fingerpay.terminal.data.DemoWallet
import pk.fingerpay.terminal.data.Party
import pk.fingerpay.terminal.data.WalletActivity
import pk.fingerpay.terminal.data.WalletRequest
import pk.fingerpay.terminal.data.WalletResult
import pk.fingerpay.terminal.ui.components.Coin
import pk.fingerpay.terminal.ui.components.Glyph
import pk.fingerpay.terminal.ui.components.Icon
import pk.fingerpay.terminal.ui.theme.Fp
import pk.fingerpay.terminal.ui.theme.Motion
import pk.fingerpay.terminal.ui.theme.Type
import java.math.BigDecimal
import java.util.UUID

// The customer and merchant wallet, in the same design as the web wallet (src/app/(accounts)/wallet-home.tsx).
// Colours are the website's Paper & Ink (Fp); only the card materials live here.
internal object Cards {
    val blueInk = Color(0xFF506EF0) // the ink the cursor drops on the website
    val silver = Brush.linearGradient(listOf(Color(0xFFF6F6F8), Color(0xFFD6D6DD)))
    val white = Brush.linearGradient(listOf(Fp.paper, Fp.paper2))
    val error = Color(0xFFA82C34)
}

/** An ink card with colour spreading from its lower right corner, like ink in water, and the ridge mark running off the side. */
@Composable
internal fun InkCard(modifier: Modifier, bloom: Color, shape: RoundedCornerShape, mark: Color = Fp.nightText.copy(alpha = .16f), content: @Composable BoxScope.() -> Unit) = Box(
    modifier.shadow(12.dp, shape, ambientColor = Fp.ink.copy(alpha = .3f), spotColor = Fp.ink.copy(alpha = .3f)).clip(shape).background(Fp.ink).drawBehind {
        drawRect(Brush.radialGradient(listOf(bloom.copy(alpha = .85f), bloom.copy(alpha = .3f), Color.Transparent), Offset(size.width * .96f, size.height * 1.12f), size.width * .66f))
    },
) {
    Coin(Modifier.matchParentSize().wrapContentSize(Alignment.TopEnd, unbounded = true).offset(x = 44.dp, y = (-8).dp).size(230.dp), color = mark)
    content()
}

private val strong = Type.body.copy(fontWeight = FontWeight(500), fontFeatureSettings = "tnum")
private val small = Type.label.copy(fontWeight = FontWeight(400))

private enum class WalletTab(val glyph: Glyph) { Home(Glyph.Home), Bills(Glyph.Bill), Activity(Glyph.List), Profile(Glyph.User) }
private enum class Sheet { Receive, Requests }
private enum class By(val label: String, val field: String) { Id("ID", "FingerPay ID"), Phone("Phone", "Mobile number"), Email("Email", "Email") }
private enum class Step { Who, Amount, Review, Done }
private sealed interface Flow {
    data class Send(val to: Party? = null) : Flow
    data class Ask(val to: Party? = null) : Flow
    data class Pay(val request: WalletRequest) : Flow
    data class Bill(val biller: Biller) : Flow
}

/** Scales to 0.96 while pressed, then springs back. */
@Composable
internal fun Modifier.pressable(label: String? = null, enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, Motion.release(), label = "press")
    return scale(scale).clickable(source, null, enabled, role = Role.Button, onClick = onClick)
        .then(if (label == null) Modifier else Modifier.semantics { contentDescription = label })
}

@Composable
internal fun MainButton(label: String, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.fillMaxWidth().pressable(enabled = enabled, onClick = onClick).heightIn(min = 58.dp).clip(CircleShape)
        .background(if (enabled) Fp.ink else Fp.paper2),
    contentAlignment = Alignment.Center,
) { Text(label, style = Type.lead, fontWeight = FontWeight(500), color = if (enabled) Fp.paper else Fp.ink2, textAlign = TextAlign.Center) }

@Composable
internal fun QuietButton(label: String, modifier: Modifier = Modifier, description: String? = null, enabled: Boolean = true, onClick: () -> Unit) = Box(
    modifier.pressable(description, enabled, onClick).heightIn(min = 48.dp).clip(CircleShape).background(Fp.paper).border(1.dp, Fp.rule, CircleShape).padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
) { Text(label, style = strong, color = Fp.ink) }

@Composable
internal fun AmountKeys(amount: String, onChange: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", ".0<").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c ->
                    val k = if (c == '<') "back" else c.toString()
                    Box(Modifier.weight(1f).pressable(if (k == "back") "Delete last digit" else if (k == ".") "Decimal point" else null) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onChange(press(amount, k)) }
                        .height(58.dp).background(Fp.paper2, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                        if (k == "back") Icon(Glyph.Back, Fp.ink) else Text(k, style = Type.title, color = Fp.ink)
                    }
                }
            }
        }
    }
}

/** One choice of a few. The highlight slides to the new choice. */
@Composable
internal fun Segments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).background(Fp.paper2, CircleShape).padding(4.dp).selectableGroup()) {
    val slot = maxWidth / labels.size
    val x by animateDpAsState(slot * selected, Motion.ui(), label = "segment")
    Box(Modifier.offset(x = x).width(slot).fillMaxHeight().shadow(2.dp, CircleShape).background(Fp.paper, CircleShape))
    Row { labels.forEachIndexed { i, label ->
        Box(Modifier.weight(1f).fillMaxHeight().selectable(i == selected, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { onSelect(i) }, contentAlignment = Alignment.Center) {
            Text(label, style = strong, color = if (i == selected) Fp.ink else Fp.ink2)
        }
    } }
}

@Composable
internal fun RoundButton(glyph: Glyph, label: String, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.pressable(label, enabled, onClick).size(48.dp).background(Fp.paper, CircleShape).border(1.dp, Fp.rule, CircleShape), contentAlignment = Alignment.Center,
) { Icon(glyph, Fp.ink, 20.dp) }

@Composable
internal fun RowLine(glyph: Glyph, title: String, detail: String, end: String? = null, credit: Boolean = false, onClick: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)).padding(vertical = 11.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(40.dp).background(if (credit) Fp.settle.copy(alpha = .09f) else Fp.paper2, CircleShape), contentAlignment = Alignment.Center) { Icon(glyph, if (credit) Fp.settle else Fp.ink, 18.dp) }
    Column(Modifier.weight(1f)) {
        Text(title, style = strong, color = Fp.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, style = small, color = Fp.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (end != null) Text(end, style = strong, color = Fp.ink)
}

@Composable
private fun MoveLine(move: WalletActivity, hidden: Boolean, onClick: () -> Unit) {
    val credit = !move.amount.startsWith("-")
    val what = when { move.kind == "bill" -> "Bill"; move.kind == "credit" -> "Demo credit"; credit -> "Received"; else -> "Sent" }
    RowLine(if (move.kind == "bill") Glyph.Bill else if (credit) Glyph.Receive else Glyph.Send, move.label, "$what · ${whenText(move.createdAt)}",
        if (hidden) "••••" else "${if (credit) "+" else "−"}PKR ${pkr(move.amount)}", credit, onClick)
}

@Composable
internal fun Fact(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(name, style = Type.body, color = Fp.ink2)
    Text(value, style = strong, color = Fp.ink, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
}

@Composable
internal fun Title(text: String) = Text(text, style = Type.display.copy(fontSize = 38.sp, lineHeight = 40.sp), color = Fp.ink, modifier = Modifier.semantics { heading() })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    email: String, wallet: DemoWallet,
    onRefresh: suspend () -> Unit,
    onLookup: suspend (String) -> Result<Party>,
    onAct: suspend (Map<String, String>) -> Result<WalletResult>,
    onSignOut: () -> Unit,
) {
    var tab by remember { mutableStateOf(WalletTab.Home) }
    var hidden by remember { mutableStateOf(false) }
    var flow by remember { mutableStateOf<Flow?>(null) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var detail by remember { mutableStateOf<WalletActivity?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var answering by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val profile = wallet.profile
    val merchant = profile.accountType == "merchant"
    val fullName = if (merchant) profile.businessName.orEmpty() else profile.fullName
    val incoming = wallet.requests.filter { it.incoming }

    // Money can arrive at any time: look again every 15 s while the wallet is on screen.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { onRefresh(); delay(15_000) } } }
    var newest by remember { mutableStateOf(wallet.activity.firstOrNull()?.id) }
    LaunchedEffect(wallet) {
        val top = wallet.activity.firstOrNull()
        if (top != null && top.id != newest && !top.amount.startsWith("-")) toast = "PKR ${pkr(top.amount)} from ${top.label}"
        newest = top?.id
    }
    LaunchedEffect(toast) { if (toast != null) { delay(3500); toast = null } }

    fun open(next: Flow) { sheet = null; detail = null; flow = next }
    fun copy() {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("FingerPay ID", showTag(wallet.tag)))
        toast = "FingerPay ID copied."
    }
    fun share() = context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "Send me money on FingerPay. My FingerPay ID is ${showTag(wallet.tag)}."), null))
    fun answer(r: WalletRequest) {
        if (answering) return
        answering = true
        scope.launch {
            onAct(mapOf("action" to if (r.incoming) "decline" else "cancel", "request" to r.id))
                .onSuccess { toast = if (r.incoming) "Request declined." else "Request cancelled." }.onFailure { toast = walletError(it) }
            answering = false
        }
    }
    val requestCard: @Composable (WalletRequest) -> Unit = { r ->
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(if (r.incoming) "${r.party.name} asks you for" else "You asked ${r.party.name} for", style = strong, color = Fp.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${showTag(r.party.tag)} · ${whenText(r.createdAt)}", style = small, color = Fp.ink2)
                }
                Text("PKR ${pkr(r.amount)}", style = strong, color = Fp.ink)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.incoming) Box(Modifier.weight(1f).pressable { open(Flow.Pay(r)) }.heightIn(min = 48.dp).clip(CircleShape).background(Fp.ink), contentAlignment = Alignment.Center) { Text("Pay", style = strong, color = Fp.paper) }
                QuietButton(if (r.incoming) "Decline" else "Cancel", Modifier.weight(1f), enabled = !answering) { answer(r) }
            }
        }
    }

    BackHandler(tab != WalletTab.Home && flow == null) { tab = WalletTab.Home }

    Box(Modifier.fillMaxSize().background(Fp.paper)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(20.dp, 16.dp, 20.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.pressable("Open your profile") { tab = WalletTab.Profile }.size(48.dp).background(Fp.paper, CircleShape).border(1.dp, Fp.rule, CircleShape), contentAlignment = Alignment.Center) {
                    Text(fullName.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(), style = strong, color = Fp.ink)
                }
                Column(Modifier.weight(1f)) {
                    Text("${if (merchant) "Shop wallet" else "Welcome back"} · demo money", style = small, color = Fp.ink2)
                    Text(if (merchant) fullName else fullName.substringBefore(' '), style = Type.lead, fontWeight = FontWeight(500), color = Fp.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    RoundButton(Glyph.Bell, if (incoming.isEmpty()) "Requests" else "Requests, ${incoming.size} waiting for you") { sheet = Sheet.Requests }
                    if (incoming.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).clearAndSetSemantics {}.background(Fp.ink, CircleShape).defaultMinSize(20.dp, 20.dp), contentAlignment = Alignment.Center) {
                        Text("${incoming.size}", style = Type.monoSmall, color = Fp.paper)
                    }
                }
            }
            AnimatedVisibility(toast != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
                var last by remember { mutableStateOf("") }
                toast?.let { last = it }
                Text(last, style = strong, color = Fp.nightText, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().background(Fp.ink, RoundedCornerShape(22.dp)).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite })
            }
            Box(Modifier.weight(1f)) {
            AnimatedContent(tab, Modifier.fillMaxSize(), transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, label = "tab") { shown ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp, 12.dp, 20.dp, 96.dp)) { // runs under the tab bar
                    when (shown) {
                        WalletTab.Home -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Total balance", style = Type.lead, color = Fp.ink2)
                                Box(Modifier.pressable(if (hidden) "Show amounts" else "Hide amounts") { hidden = !hidden }.size(48.dp), contentAlignment = Alignment.Center) { Icon(if (hidden) Glyph.EyeOff else Glyph.Eye, Fp.ink2, 18.dp) }
                            }
                            Balance(wallet.balance, hidden)
                            Text(buildAnnotatedString {
                                if (hidden) append("This month hidden") else {
                                    withStyle(SpanStyle(color = Fp.settle)) { append("+PKR ${pkr(wallet.monthIn)}") }
                                    append(" in · −PKR ${pkr(wallet.monthOut)} out this month")
                                }
                            }, style = Type.label, color = Fp.ink, modifier = Modifier.padding(top = 6.dp))
                            Spacer(Modifier.height(18.dp))
                            Deck(wallet, fullName, hidden)
                            Spacer(Modifier.height(20.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                ActionButton("Send", Glyph.Send, true) { open(Flow.Send()) }
                                ActionButton("Receive", Glyph.Receive) { sheet = Sheet.Receive }
                                ActionButton("Request", Glyph.Plus) { open(Flow.Ask()) }
                                ActionButton("Pay bills", Glyph.Bill) { tab = WalletTab.Bills }
                            }
                            if (incoming.isNotEmpty()) {
                                Section("Waiting for you")
                                incoming.take(2).forEach { requestCard(it) }
                            }
                            Section("Recent activity")
                            wallet.activity.take(4).forEach { m -> MoveLine(m, hidden) { detail = m } }
                        }
                        WalletTab.Bills -> {
                            Title("Pay a bill.")
                            Text("Billers are simulated. Paying one uses demo money and settles no real bill.", style = Type.body, color = Fp.ink2, modifier = Modifier.padding(vertical = 12.dp))
                            wallet.billers.forEach { b -> RowLine(glyphOf(b), b.name, if (b.category == "mobile") "Mobile top-up" else b.category.replaceFirstChar { it.uppercase() }) { open(Flow.Bill(b)) } }
                        }
                        WalletTab.Activity -> {
                            Title("Activity.")
                            Spacer(Modifier.height(12.dp))
                            wallet.activity.forEach { m -> MoveLine(m, hidden) { detail = m } }
                        }
                        WalletTab.Profile -> {
                            Title("Profile.")
                            Column(Modifier.padding(vertical = 16.dp).fillMaxWidth().border(1.dp, Fp.rule, RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Your FingerPay ID", style = Type.body, color = Fp.ink2)
                                Text(showTag(wallet.tag), style = Type.display, color = Fp.ink)
                                QuietButton("Copy ID") { copy() }
                            }
                            listOf("Email" to email, "Full name" to profile.fullName, "Mobile" to profile.phone, "Date of birth" to profile.dateOfBirth, "Occupation" to profile.occupation,
                                "Address" to "${profile.address}, ${profile.city} ${profile.postalCode}").forEach { Fact(it.first, it.second) }
                            if (merchant) {
                                listOf("Business" to profile.businessName, "Category" to profile.businessType, "Shop address" to "${profile.businessAddress.orEmpty()}, ${profile.businessCity.orEmpty()}",
                                    "NTN / Registration" to profile.registrationNumber).forEach { Fact(it.first, it.second.orEmpty().ifBlank { "Not provided" }) }
                                Text("Ask your FingerPay administrator to activate your shop and connect a terminal before accepting thumb payments.", style = Type.body, color = Fp.ink2, modifier = Modifier.padding(top = 12.dp))
                            }
                            Spacer(Modifier.height(20.dp))
                            QuietButton("Sign out", Modifier.fillMaxWidth(), onClick = onSignOut)
                            Text("FingerPay is a student prototype. All balances, transfers and bill payments are simulated and have no cash value.", style = Type.label, color = Fp.ink2, modifier = Modifier.padding(vertical = 16.dp))
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter)) { Dock(tab) { tab = it } }
            }
        }
        AnimatedContent(flow, transitionSpec = { (fadeIn(tween(200)) + slideInVertically(Motion.ui()) { it / 12 }) togetherWith (fadeOut(tween(160)) + slideOutVertically(Motion.ui()) { it / 12 }) }, label = "flow") { current ->
            if (current != null) FlowScreen(current, wallet, onLookup, onAct) { flow = null }
        }
    }

    if (sheet != null || detail != null) ModalBottomSheet(onDismissRequest = { sheet = null; detail = null }, containerColor = Fp.paper, contentColor = Fp.ink) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp, 0.dp, 20.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val d = detail
            if (d != null) {
                Text("${if (d.amount.startsWith("-")) "−" else "+"}PKR ${pkr(d.amount)}", style = Type.title)
                Column {
                    Fact(when { d.kind == "bill" -> "Biller (simulated)"; d.kind == "credit" -> "Source"; d.amount.startsWith("-") -> "To"; else -> "From" }, d.label)
                    d.party?.let { Fact("FingerPay ID", showTag(it.tag)) }
                    d.referenceLast4?.let { Fact("Reference", "••$it") }
                    Fact("Date", whenText(d.createdAt))
                    Fact("Balance after", "PKR ${pkr(d.balanceAfter)}")
                    Fact("Payment no.", d.id.take(8).uppercase())
                }
                d.party?.let { p -> QuietButton("Send to ${p.name}", Modifier.fillMaxWidth()) { open(Flow.Send(p)) } }
            } else if (sheet == Sheet.Receive) {
                Text("Receive money.", style = Type.title)
                Text("Give this ID to the person paying you. They can also use your mobile number or email.", style = Type.body, color = Fp.ink2)
                Text(showTag(wallet.tag), style = Type.display, color = Fp.ink)
                MainButton("Share my ID") { share() }
                QuietButton("Copy ID", Modifier.fillMaxWidth()) { copy(); sheet = null }
                QuietButton("Request an amount instead", Modifier.fillMaxWidth()) { open(Flow.Ask()) }
            } else {
                Text("Requests.", style = Type.title)
                if (wallet.requests.isEmpty()) Text("Nothing is waiting. When someone asks you for money, it shows up here.", style = Type.body, color = Fp.ink2)
                wallet.requests.forEach { requestCard(it) }
                QuietButton("Request money", Modifier.fillMaxWidth()) { open(Flow.Ask()) }
            }
        }
    }
}

private fun glyphOf(b: Biller) = when (b.category) { "electricity" -> Glyph.Electricity; "gas" -> Glyph.Gas; "internet" -> Glyph.Internet; "mobile" -> Glyph.Mobile; else -> Glyph.Bill }

@Composable
private fun Section(text: String) = Text(text, style = Type.title.copy(fontSize = 20.sp), color = Fp.ink, modifier = Modifier.padding(top = 24.dp, bottom = 6.dp).semantics { heading() })

/** Counts to the new balance; at rest it always shows the server's exact figure. */
@Composable
private fun Balance(value: String, hidden: Boolean) {
    val exact = money(value)
    val paisa by animateFloatAsState(exact.movePointRight(2).toFloat(), tween(700), label = "balance")
    val moving = kotlin.math.abs(paisa - exact.movePointRight(2).toFloat()) >= 1f
    val shown = pkr(if (moving) BigDecimal(paisa.toLong()).movePointLeft(2) else exact)
    Row(Modifier.clearAndSetSemantics { contentDescription = if (hidden) "Balance hidden" else "PKR ${pkr(exact)}" }) {
        if (hidden) Text("••••••", style = Type.hero, color = Fp.ink)
        else {
            Text("PKR ", style = Type.display.copy(fontSize = 30.sp), color = Fp.ink2, modifier = Modifier.alignByBaseline())
            Text(shown.substringBefore('.'), style = Type.hero.copy(fontFeatureSettings = "tnum"), color = Fp.ink, modifier = Modifier.alignByBaseline())
            Text(".${shown.substringAfter('.')}", style = Type.display.copy(fontSize = 30.sp), color = Fp.ink2, modifier = Modifier.alignByBaseline())
        }
    }
}

@Composable
private fun Deck(wallet: DemoWallet, name: String, hidden: Boolean) {
    var order by remember { mutableStateOf(listOf(0, 1, 2)) } // front first
    val step = 28.dp
    fun secret(v: String) = if (hidden) "••••••" else pkr(v)
    Box(Modifier.fillMaxWidth()) {
        listOf(
            listOf(if (wallet.profile.accountType == "merchant") "Shop wallet" else "My wallet", showTag(wallet.tag), "FingerPay ID · $name"),
            listOf("Money in", "PKR ${secret(wallet.monthIn)}", "Received this month"),
            listOf("Money out", "PKR ${secret(wallet.monthOut)}", "Sent and paid this month"),
        ).forEachIndexed { id, (title, value, label) ->
            val depth = order.indexOf(id)
            val y by animateDpAsState(step * (2 - depth), Motion.sheet(), label = "y")
            val inset by animateDpAsState(7.dp * depth, Motion.sheet(), label = "inset")
            val ink = if (id == 0) Fp.nightText else Fp.ink
            val quiet = when (id) { 0 -> Color(0xFFC7C7CC); 1 -> Color(0xFF4A4A4F); else -> Fp.ink2 }
            val shape = RoundedCornerShape(20.dp)
            // The spring overshoots past zero, and negative padding crashes.
            val place = Modifier.zIndex(3f - depth).padding(top = y.coerceAtLeast(0.dp)).padding(horizontal = inset.coerceAtLeast(0.dp)).fillMaxWidth().aspectRatio(1.61f)
            val face: @Composable () -> Unit = { Column(
                Modifier.fillMaxSize()
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { order = listOf(id) + order.filter { it != id } }
                    .clearAndSetSemantics { contentDescription = "$title: $value. $label"; selected = depth == 0; role = Role.Button; onClick { order = listOf(id) + order.filter { it != id }; true } }
                    .padding(horizontal = 16.dp),
            ) {
                Row(Modifier.height(step + 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("FingerPay", style = Type.lead, fontWeight = FontWeight(500), color = ink)
                    Text("  $title", style = Type.label, color = quiet, modifier = Modifier.weight(1f))
                    if (depth > 0) Text(value, style = strong, color = ink)
                }
                Spacer(Modifier.weight(1f))
                Text(value, style = Type.title.copy(fontSize = 28.sp, lineHeight = 34.sp), color = ink)
                Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = small, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(Glyph.Wave, ink, 20.dp)
                }
            } }
            if (id == 0) InkCard(place, Cards.blueInk, shape, mark = if (depth == 0) Fp.nightText.copy(alpha = .16f) else Color.Transparent) { face() }
            else Box(place.shadow(8.dp, shape, ambientColor = Fp.ink.copy(alpha = .2f), spotColor = Fp.ink.copy(alpha = .2f)).clip(shape).background(if (id == 1) Cards.silver else Cards.white).border(1.dp, Fp.rule, shape)) {
                if (depth == 0) Coin(Modifier.matchParentSize().wrapContentSize(Alignment.TopEnd, unbounded = true).offset(x = 44.dp, y = (-8).dp).size(230.dp), color = Fp.ink.copy(alpha = .1f))
                face()
            }
        }
    }
}

@Composable
private fun ActionButton(label: String, glyph: Glyph, primary: Boolean = false, onClick: () -> Unit) = Column(
    Modifier.pressable(onClick = onClick).widthIn(min = 68.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Box(Modifier.size(54.dp).clip(CircleShape).background(if (primary) Fp.ink else Fp.paper).border(1.dp, Fp.rule, CircleShape), contentAlignment = Alignment.Center) { Icon(glyph, if (primary) Fp.paper else Fp.ink, 20.dp) }
    Text(label, style = Type.label, color = Fp.ink)
}

@Composable
private fun Dock(current: WalletTab, onSelect: (WalletTab) -> Unit) = BoxWithConstraints(
    Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().height(62.dp).shadow(10.dp, CircleShape, ambientColor = Fp.ink.copy(alpha = .25f), spotColor = Fp.ink.copy(alpha = .25f)).background(Fp.paper, CircleShape).border(1.dp, Fp.rule, CircleShape).padding(5.dp),
) {
    val slot = maxWidth / WalletTab.entries.size
    val x by animateDpAsState(slot * current.ordinal, Motion.sheet(), label = "tab")
    Box(Modifier.offset(x = x).width(slot).fillMaxHeight().background(Brush.verticalGradient(listOf(Fp.paper2, Color(0xFFECECEF))), CircleShape).border(1.dp, Fp.ink.copy(alpha = .05f), CircleShape))
    Row(Modifier.fillMaxSize()) {
        WalletTab.entries.forEach { t ->
            Column(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(t) }.semantics { selected = t == current },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(t.glyph, if (t == current) Fp.ink else Fp.ink2, 18.dp)
                Text(t.name, style = Type.monoSmall, color = if (t == current) Fp.ink else Fp.ink2)
            }
        }
    }
}

/** Fills while held for 1.2 s; letting go early cancels. TalkBack's double tap counts as confirmed. */
@Composable
private fun HoldButton(label: String, enabled: Boolean, onConfirm: () -> Unit) {
    var holding by remember { mutableStateOf(false) }
    val fill by animateFloatAsState(if (holding) 1f else 0f, if (holding) tween(1200, easing = LinearEasing) else tween(250), label = "hold")
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val confirm by rememberUpdatedState(onConfirm)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(CircleShape).background(if (enabled) Fp.ink else Fp.paper2)
            .drawBehind { drawRect(Fp.settle, size = size.copy(width = size.width * fill)) }
            .pointerInput(enabled) {
                if (enabled) detectTapGestures(onPress = {
                    holding = true
                    // A plain delay, not the animation, is the timer: with animations off the fill would finish at once.
                    val timer = scope.launch { delay(1200); haptic.performHapticFeedback(HapticFeedbackType.LongPress); confirm() }
                    try { tryAwaitRelease() } finally { timer.cancel(); holding = false }
                })
            }
            .semantics(mergeDescendants = true) { role = Role.Button; if (enabled) onClick { confirm(); true } else disabled() },
        contentAlignment = Alignment.Center,
    ) { Text(label, style = Type.lead, fontWeight = FontWeight(500), color = if (enabled) Fp.paper else Fp.ink2) }
}

@Composable
private fun FlowScreen(flow: Flow, wallet: DemoWallet, onLookup: suspend (String) -> Result<Party>, onAct: suspend (Map<String, String>) -> Result<WalletResult>, onClose: () -> Unit) {
    val preset = when (flow) { is Flow.Send -> flow.to; is Flow.Ask -> flow.to; is Flow.Pay -> flow.request.party; is Flow.Bill -> null }
    val biller = (flow as? Flow.Bill)?.biller
    val first = if (flow is Flow.Pay) Step.Review else if (preset != null) Step.Amount else Step.Who
    var step by remember { mutableStateOf(first) }
    var typed by remember { mutableStateOf("") } // a FingerPay ID, mobile number or email, or the bill reference
    var by by remember { mutableStateOf(By.Id) }
    var looking by remember { mutableStateOf(false) }
    var emailAsked by remember { mutableStateOf("") }
    var party by remember { mutableStateOf(preset) }
    var amount by remember { mutableStateOf((flow as? Flow.Pay)?.request?.amount.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var receipt by remember { mutableStateOf("") }
    // One key per payment the user reviews: a retry reuses it, so the ledger can never take the money twice.
    var key by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val spends = flow !is Flow.Ask
    val value = money(amount)
    val balance = money(wallet.balance)
    val short = spends && value > balance
    val target = biller?.name ?: party?.name.orEmpty()
    val mobile = biller?.category == "mobile"
    val ready = if (biller != null) typed.length == biller.referenceDigits && (!mobile || typed.startsWith("03")) else party != null

    fun go(next: Step) { error = null; if (next == Step.Review) key = UUID.randomUUID().toString(); step = next }
    fun back() { if (busy) return; if (step == first || step == Step.Done) onClose() else go(Step.entries[step.ordinal - 1]) }
    fun submit() {
        if (busy) return
        busy = true; error = null
        val exact = value.setScale(2).toPlainString()
        val action = when (flow) {
            is Flow.Pay -> mapOf("action" to "pay", "request" to flow.request.id)
            is Flow.Bill -> mapOf("action" to "bill", "key" to key, "biller" to flow.biller.code, "reference" to typed, "amount" to exact)
            is Flow.Send -> mapOf("action" to "send", "key" to key, "to" to party!!.tag, "amount" to exact)
            is Flow.Ask -> mapOf("action" to "request", "key" to key, "to" to party!!.tag, "amount" to exact)
        }
        scope.launch {
            onAct(action).onSuccess { r -> receipt = if (flow is Flow.Pay) r.wallet.activity.first().id else r.id; go(Step.Done) }.onFailure { error = walletError(it, spends) }
            busy = false
        }
    }

    BackHandler { back() }
    // Look the person up as soon as an ID or number is complete, so the name is confirmed before any amount is typed.
    // Nobody can tell when an email is complete, so that one waits for the button.
    val asked = when {
        biller != null || party != null -> ""
        by == By.Email -> emailAsked
        by == By.Phone -> typed.takeIf { it.length == 11 && it.startsWith("03") }.orEmpty()
        else -> typed.takeIf { it.length == 8 }.orEmpty()
    }
    LaunchedEffect(asked) {
        if (asked.isEmpty()) return@LaunchedEffect
        looking = true
        try { onLookup(asked).onSuccess { party = it }.onFailure { error = walletError(it); emailAsked = "" } } finally { looking = false }
    }
    fun type(v: String) { if (v != typed) { typed = v; party = null; emailAsked = ""; error = null } }
    val emailReady = by == By.Email && party == null && !looking && Regex("""\S+@\S+\.\S{2,}""").matches(typed.trim())
    fun next() { if (ready) go(Step.Amount) else if (biller == null && emailReady) { error = null; emailAsked = typed.trim() } }

    Column(Modifier.fillMaxSize().background(Fp.paper).clickable(remember { MutableInteractionSource() }, null, enabled = false) {}.pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding().padding(20.dp, 16.dp)) {
        if (step != Step.Done) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RoundButton(if (step == first) Glyph.Close else Glyph.Back, if (step == first) "Close" else "Back", !busy) { back() }
            Row(Modifier.weight(1f).padding(end = 48.dp).clearAndSetSemantics { contentDescription = "Step ${step.ordinal - first.ordinal + 1} of ${3 - first.ordinal}" }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Step.entries.subList(first.ordinal, 3).forEach { s ->
                    val on by animateFloatAsState(if (s <= step) 1f else 0f, tween(220), label = "step")
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Fp.rule)) { Box(Modifier.fillMaxHeight().fillMaxWidth(on).background(Fp.ink, CircleShape)) }
                }
            }
        }
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = {
            val way = if (targetState > initialState) 1 else -1
            (fadeIn(tween(200)) + slideInHorizontally(Motion.ui()) { way * it / 8 }) togetherWith (fadeOut(tween(140)) + slideOutHorizontally(Motion.ui()) { -way * it / 8 })
        }, label = "step") { shown ->
            Column(Modifier.fillMaxSize().padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (shown) {
                    Step.Who -> {
                        Title(when { biller == null && spends -> "Who are you paying?"; biller == null -> "Who are you asking?"; mobile -> "Top up ${biller.name}."; else -> "Pay ${biller.name}." })
                        if (biller == null) Segments(By.entries.map { it.label }, by.ordinal) { by = By.entries[it]; type("") }
                        val phone = biller == null && by == By.Phone
                        val wrongStart = (mobile || phone) && typed.length > 1 && !typed.startsWith("03")
                        OutlinedTextField(
                            value = typed, // no space added while typing: it would misplace the cursor
                            onValueChange = { v ->
                                type(when { biller != null -> v.filter(Char::isDigit).take(biller.referenceDigits); by == By.Id -> cleanTag(v); by == By.Phone -> cleanPhone(v); else -> v.take(254) })
                            },
                            label = { Text(biller?.referenceLabel ?: by.field) },
                            supportingText = { Text(error ?: when { wrongStart -> "Mobile numbers start with 03."; biller != null -> "${typed.length} of ${biller.referenceDigits} digits${if (mobile) ", starting with 03" else ""}"; looking -> "Looking…"; phone -> "The mobile number they signed up with."; by == By.Email -> "The email they signed up with."; else -> "${typed.length} of 8 characters. It's on the other person's wallet card." }) },
                            isError = error != null || wrongStart, singleLine = true, textStyle = Type.title.copy(fontFeatureSettings = "tnum"), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                            keyboardOptions = KeyboardOptions(
                                capitalization = if (by == By.Id) KeyboardCapitalization.Characters else KeyboardCapitalization.None, autoCorrectEnabled = false,
                                keyboardType = when { biller != null -> KeyboardType.Number; phone -> KeyboardType.Phone; by == By.Email -> KeyboardType.Email; else -> KeyboardType.Password },
                                imeAction = if (by == By.Email) ImeAction.Search else ImeAction.Next,
                            ),
                            keyboardActions = KeyboardActions { next() },
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Fp.ink, unfocusedTextColor = Fp.ink, errorTextColor = Fp.ink, cursorColor = Fp.ink, focusedBorderColor = Fp.ink, unfocusedBorderColor = Fp.night2,
                                focusedLabelColor = Fp.ink, unfocusedLabelColor = Fp.ink2, focusedSupportingTextColor = Fp.ink2, unfocusedSupportingTextColor = Fp.ink2, errorBorderColor = Cards.error, errorLabelColor = Cards.error, errorSupportingTextColor = Cards.error),
                        )
                        party?.let { p -> Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { RowLine(Glyph.Check, p.name, showTag(p.tag), credit = true) } }
                        if (phone && party != null) Text("Phone numbers aren't verified yet. Make sure this is the right person.", style = Type.label, color = Fp.ink2)
                        val people = wallet.activity.mapNotNull { it.party }.distinctBy { it.tag }.take(5)
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            if (biller == null && party == null && people.isNotEmpty()) {
                                Text("Recent", style = Type.label, color = Fp.ink2)
                                people.forEach { p -> RowLine(Glyph.User, p.name, showTag(p.tag)) { type(p.tag); by = By.Id; party = p } }
                            }
                        }
                        MainButton(if (biller != null || by != By.Email || party != null) "Continue" else if (looking) "Looking…" else "Find person", ready || emailReady) { next() }
                    }
                    Step.Amount -> {
                        Title("How much?")
                        Text("${if (spends) "To" else "Asking"} $target", style = Type.body, color = Fp.ink2)
                        Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                            val tint = if (short) Cards.error else Fp.ink
                            Text("PKR ", style = Type.display, color = Fp.ink2, modifier = Modifier.alignByBaseline())
                            Text(amount.ifEmpty { "0" }, style = Type.amount.copy(fontFeatureSettings = "tnum"), color = if (amount.isEmpty()) Fp.ink3 else tint, maxLines = 1, modifier = Modifier.alignByBaseline())
                        }
                        Text(if (!spends) "They choose whether to pay." else "You have PKR ${pkr(balance)}${if (short) ". Enter a smaller amount." else ""}", style = Type.body, color = if (short) Cards.error else Fp.ink2)
                        Spacer(Modifier.weight(1f))
                        AmountKeys(amount) { amount = it }
                        val ok = value.signum() > 0 && !short
                        MainButton(if (value.signum() > 0) "Continue" else "Enter an amount", ok) { go(Step.Review) }
                    }
                    Step.Review -> {
                        Title("Check the details.")
                        Text("PKR ${pkr(value)}", style = Type.hero.copy(fontSize = 46.sp, letterSpacing = (-.04).em), color = Fp.ink, maxLines = 1)
                        Column {
                            Fact(if (spends) "To" else "From", target)
                            if (biller != null) { Fact(biller.referenceLabel, typed); Fact("Biller", "Simulated") } else { if (by != By.Id) Fact(by.field, typed.trim()); Fact("FingerPay ID", showTag(party?.tag.orEmpty())) }
                            if (spends) { Fact("Fee", "PKR 0.00"); Fact("Balance after", if (short) "Not enough balance" else "PKR ${pkr(balance - value)}") }
                        }
                        (error ?: if (short && !busy) "You have PKR ${pkr(balance)}, which is not enough." else null)?.let { Text(it, style = Type.body, color = Cards.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
                        Spacer(Modifier.weight(1f))
                        if (spends) {
                            HoldButton(if (busy) "Please wait…" else if (short) "Not enough balance" else "Hold to pay PKR ${pkr(value)}", !busy && !short) { submit() }
                            Text("Payments can't be undone. Check the ${if (biller != null) "number" else "name"} first.", style = Type.label, color = Fp.ink2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        } else MainButton(if (busy) "Please wait…" else "Request PKR ${pkr(value)}", !busy) { submit() }
                    }
                    Step.Done -> {
                        InkCard(Modifier.fillMaxWidth(), Fp.settle, RoundedCornerShape(24.dp)) { Column(Modifier.padding(20.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Glyph.Check, Fp.settleNight)
                                Text(if (!spends) "Request sent" else if (biller != null) "Bill paid" else "Payment sent", style = Type.lead, fontWeight = FontWeight(500), color = Fp.settleNight)
                            }
                            Text("PKR ${pkr(value)}", style = Type.hero.copy(fontSize = 44.sp), color = Fp.nightText, maxLines = 1)
                            Text(if (!spends) "$target can now pay or decline." else if (biller != null) "$target, paid with demo money." else "$target has it now.", style = strong, color = Fp.nightText)
                        } }
                        Column {
                            if (spends) { Fact("Fee", "PKR 0.00"); Fact("Balance", "PKR ${pkr(wallet.balance)}") }
                            if (biller != null) { Fact(biller.referenceLabel, "••${typed.takeLast(4)}"); Fact("Biller", "Simulated, no real bill paid") }
                            Fact(if (spends) "Payment no." else "Request no.", receipt.take(8).uppercase())
                        }
                        Spacer(Modifier.weight(1f))
                        MainButton("Done", onClick = onClose)
                    }
                }
            }
        }
    }
}
