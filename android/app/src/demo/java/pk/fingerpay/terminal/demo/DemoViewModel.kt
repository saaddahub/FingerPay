package pk.fingerpay.terminal.demo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pk.fingerpay.terminal.data.Api
import pk.fingerpay.terminal.data.ApiException
import pk.fingerpay.terminal.data.DemoWallet
import pk.fingerpay.terminal.data.OfflineException
import pk.fingerpay.terminal.data.Party
import pk.fingerpay.terminal.data.SecureStore
import pk.fingerpay.terminal.data.TerminalKeys
import pk.fingerpay.terminal.data.WalletRequest
import pk.fingerpay.terminal.ui.screens.money
import pk.fingerpay.terminal.ui.screens.walletError
import java.math.BigDecimal
import java.util.UUID

enum class Mode(val title: String, val detail: String, val shop: Boolean = false, val payer: Boolean = false) {
    Practice("Practice, no internet", "Made-up shoppers. Nothing leaves this phone."),
    OnePhone("Live, one phone", "The shop charges and the customer pays on this phone.", shop = true, payer = true),
    Shop("Live, two phones: the shop", "Charge here. The customer approves on their phone.", shop = true),
    Customer("Live, two phones: the customer", "Approve what the shop charges.", payer = true),
}

/** Who a signed-in account belongs to. One phone can hold both. */
enum class Side(val slot: String, val accountType: String) { Shop("demoShop", "merchant"), Payer("demoPayer", "customer") }

data class Pretend(val name: String, val balance: BigDecimal)

sealed interface Stage {
    data object Idle : Stage
    data class Thumb(val amount: String) : Stage
    /** Two phones: the request is on the customer's phone. [seen] are the shop's payments from before it. */
    data class Approval(val amount: String, val request: String, val seen: Set<String>) : Stage
    data class Paying(val amount: String) : Stage
    data class Paid(val amount: String, val from: String, val to: String, val left: String?) : Stage
    data class Refused(val amount: String, val title: String, val detail: String, val offline: Boolean = false) : Stage
}

data class DemoState(
    val loading: Boolean = true,
    val mode: Mode = Mode.Practice,
    val setup: Boolean = false,
    val stage: Stage = Stage.Idle,
    val entry: String = "",
    val shop: DemoWallet? = null,
    val payer: DemoWallet? = null,
    val customer: Party? = null,
    val pretend: List<Pretend> = PRETEND,
    val picked: Int = 0,
    val busy: Boolean = false,
    val offline: Boolean = false,
    val notice: String? = null,
) {
    val ready get() = (!mode.shop || shop != null) && (!mode.payer || payer != null) && (mode != Mode.Shop || customer != null)
    val shopName get() = if (mode == Mode.Practice) "Campus Café" else shop?.let(::nameOf) ?: "the shop"
    val asked: WalletRequest? get() = if (mode == Mode.Customer) payer?.requests?.firstOrNull { it.incoming } else null
}

val PRETEND = listOf(Pretend("Ayesha K.", BigDecimal("5000.00")), Pretend("Bilal R.", BigDecimal("1200.00")), Pretend("Sana M.", BigDecimal("40.00")))

fun nameOf(w: DemoWallet) = w.profile.businessName ?: w.profile.fullName

/** The shopper after paying, or null when the balance is too low. */
fun Pretend.pay(amount: String): Pretend? = (balance - money(amount)).takeIf { it.signum() >= 0 }?.let { copy(balance = it) }

/** What became of a request: null while it waits, true once its money arrived, false when it was declined. */
fun approved(shop: DemoWallet, s: Stage.Approval, from: String): Boolean? = when {
    shop.requests.any { it.id == s.request } -> null
    else -> shop.activity.any { it.id !in s.seen && it.party?.tag == from && money(it.amount).compareTo(money(s.amount)) == 0 }
}

/** The live modes move demo money between two real FingerPay wallets with the same API as the apps. A matched thumb
 *  only lets this phone use the payer's own signed-in session; no fingerprint data reaches the app or the server. */
class DemoViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SecureStore(app)
    private val keys = TerminalKeys(app)
    private val api = Side.entries.associateWith { Api(store, keys, it.slot) }
    private val _state = MutableStateFlow(DemoState())
    val state: StateFlow<DemoState> = _state
    /** One key per charge: a retry reuses it, so the ledger can never take the money twice. */
    private var key = ""

    init {
        viewModelScope.launch {
            val mode = Mode.entries.firstOrNull { it.name == store.get("demoMode") } ?: Mode.Practice
            val customer = store.get("demoCustomer")?.split('\n')?.takeIf { it.size == 2 }?.let { Party(it[0], it[1]) }
            _state.update { it.copy(mode = mode, customer = customer) }
            guard { Side.entries.forEach { if (api.getValue(it).restore()) load(it) } }
            _state.update { it.copy(loading = false, setup = !it.ready && !it.offline) }
        }
    }

    private suspend fun guard(block: suspend () -> Unit) {
        try {
            block()
            _state.update { it.copy(offline = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(offline = e is OfflineException, notice = if (e is OfflineException && !it.setup) null else walletError(e)) }
        }
        _state.update { it.copy(busy = false) }
    }

    private fun put(side: Side, w: DemoWallet?) = _state.update { if (side == Side.Shop) it.copy(shop = w) else it.copy(payer = w) }

    private suspend fun load(side: Side) {
        val a = api.getValue(side)
        val w = try { a.account().wallet } catch (e: ApiException) { if (e.status == 401) { a.signOut(); put(side, null) }; throw e }
        val problem = when {
            w == null -> "Finish this account's details on the FingerPay website first."
            w.profile.accountType != side.accountType -> "That is a ${w.profile.accountType} account. Sign in with a ${side.accountType} account."
            else -> null
        }
        if (problem != null) { a.signOut(); throw ApiException(400, "WRONG_ACCOUNT", problem) }
        put(side, w)
    }

    // ── Setup ──────────────────────────────────────────────────────────────────────────────────────
    fun openSetup(open: Boolean) {
        _state.update { it.copy(setup = open, notice = null, stage = Stage.Idle) }
        if (open) viewModelScope.launch {
            val s = _state.value // fresh balances; without internet the old ones stay
            runCatching { if (s.shop != null) load(Side.Shop) }
            runCatching { if (s.payer != null) load(Side.Payer) }
        }
    }
    fun choose(mode: Mode) {
        _state.update { it.copy(mode = mode, notice = null, offline = false) }
        viewModelScope.launch { store.put("demoMode", mode.name) }
    }
    fun signIn(side: Side, email: String, password: String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            guard {
                if (!api.getValue(side).signIn(email, password)) throw ApiException(400, "UNVERIFIED", "Confirm this account's email on the FingerPay website first.")
                load(side)
            }
        }
    }
    fun signOut(side: Side) = viewModelScope.launch { put(side, null); api.getValue(side).signOut() }
    fun findCustomer(to: String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch { guard { setCustomer(api.getValue(Side.Shop).lookup(to.trim())) } }
    }
    fun forgetCustomer() = viewModelScope.launch { setCustomer(null) }
    private suspend fun setCustomer(p: Party?) {
        _state.update { it.copy(customer = p) }
        store.put("demoCustomer", p?.let { "${it.name}\n${it.tag}" })
    }

    // ── Charging ───────────────────────────────────────────────────────────────────────────────────
    fun type(entry: String) = _state.update { it.copy(entry = entry, notice = null) }
    fun pick(i: Int) = _state.update { it.copy(picked = i) }

    fun charge() {
        val s = _state.value
        val amount = money(s.entry).setScale(2).toPlainString()
        key = UUID.randomUUID().toString()
        if (s.mode == Mode.Shop) request(amount) else _state.update { it.copy(stage = Stage.Thumb(amount)) }
    }

    private fun request(amount: String) = pay(amount) {
        val s = _state.value
        val seen = s.shop!!.activity.map { it.id }.toSet()
        val r = api.getValue(Side.Shop).wallet(mapOf("action" to "request", "key" to key, "to" to s.customer!!.tag, "amount" to amount))
        put(Side.Shop, r.wallet)
        Stage.Approval(amount, r.id, seen)
    }

    private fun pay(amount: String, block: suspend () -> Stage) {
        if (_state.value.stage is Stage.Paying) return
        _state.update { it.copy(stage = Stage.Paying(amount)) }
        viewModelScope.launch {
            val next = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Stage.Refused(amount, if (e is OfflineException) "No internet" else "Not paid", walletError(e, spends = _state.value.mode.payer), e is OfflineException)
            }
            _state.update { it.copy(stage = next) }
        }
    }

    /** Called only after the phone matched a saved thumb. */
    fun thumbMatched() {
        val s = _state.value
        val asked = s.asked
        val amount = (s.stage as? Stage.Thumb)?.amount ?: asked?.amount ?: return
        when (s.mode) {
            Mode.Practice -> {
                val who = s.pretend[s.picked]
                val after = who.pay(amount)
                _state.update {
                    if (after == null) it.copy(stage = Stage.Refused(amount, "Not enough balance", "${who.name} has PKR ${who.balance}. No money moved."))
                    else it.copy(pretend = it.pretend.toMutableList().apply { set(s.picked, after) }, stage = Stage.Paid(amount, who.name, s.shopName, after.balance.toPlainString()))
                }
            }
            Mode.OnePhone -> pay(amount) {
                val r = api.getValue(Side.Payer).wallet(mapOf("action" to "send", "key" to key, "to" to s.shop!!.tag, "amount" to amount))
                put(Side.Payer, r.wallet)
                Stage.Paid(amount, nameOf(r.wallet), s.shopName, r.wallet.balance)
            }
            Mode.Customer -> if (asked != null) pay(amount) {
                val r = api.getValue(Side.Payer).wallet(mapOf("action" to "pay", "request" to asked.id))
                put(Side.Payer, r.wallet)
                Stage.Paid(amount, nameOf(r.wallet), asked.party.name, r.wallet.balance)
            }
            Mode.Shop -> Unit
        }
    }

    fun thumbRefused(detail: String) {
        val s = _state.value
        val amount = (s.stage as? Stage.Thumb)?.amount ?: s.asked?.amount ?: return
        _state.update { it.copy(stage = Stage.Refused(amount, "Thumb not recognised", detail)) }
    }

    /** Runs every few seconds while the screen is in front: the shop waits for approval, the customer for a charge. */
    suspend fun poll() {
        val s = _state.value
        val waiting = s.stage as? Stage.Approval
        if (waiting != null) guard {
            load(Side.Shop)
            val now = _state.value
            val from = now.customer ?: return@guard
            val paid = approved(now.shop!!, waiting, from.tag) ?: return@guard
            if (!paid) key = UUID.randomUUID().toString() // "Try again" is a new charge, not the declined one
            _state.update {
                if (it.stage != waiting) it
                else if (paid) it.copy(stage = Stage.Paid(waiting.amount, from.name, it.shopName, null))
                else it.copy(stage = Stage.Refused(waiting.amount, "Declined", "${from.name} didn't approve this payment. No money moved."))
            }
        } else if (s.mode == Mode.Customer && s.stage == Stage.Idle && s.payer != null) guard { load(Side.Payer) }
    }

    fun retry() {
        val s = _state.value
        val amount = (s.stage as? Stage.Refused)?.amount ?: return
        when (s.mode) {
            Mode.Shop -> request(amount)
            Mode.Customer -> _state.update { it.copy(stage = Stage.Idle) }
            else -> _state.update { it.copy(stage = Stage.Thumb(amount)) }
        }
    }

    /** The internet failed mid-demo: carry on with the same amount and a pretend shopper. */
    fun goPractice() {
        val amount = (_state.value.stage as? Stage.Refused)?.amount
        choose(Mode.Practice)
        _state.update { it.copy(stage = if (amount == null) Stage.Idle else Stage.Thumb(amount)) }
    }

    fun decline() {
        val asked = _state.value.asked ?: return
        viewModelScope.launch { guard { put(Side.Payer, api.getValue(Side.Payer).wallet(mapOf("action" to "decline", "request" to asked.id)).wallet) } }
    }

    fun newSale() {
        val waiting = _state.value.stage as? Stage.Approval
        _state.update { it.copy(stage = Stage.Idle, entry = "", notice = null) }
        if (waiting != null) viewModelScope.launch { guard { put(Side.Shop, api.getValue(Side.Shop).wallet(mapOf("action" to "cancel", "request" to waiting.request)).wallet) } }
    }
}
