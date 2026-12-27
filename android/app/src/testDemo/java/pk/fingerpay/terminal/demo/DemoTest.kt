package pk.fingerpay.terminal.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pk.fingerpay.terminal.data.AccountProfile
import pk.fingerpay.terminal.data.DemoWallet
import pk.fingerpay.terminal.data.Party
import pk.fingerpay.terminal.data.WalletActivity
import pk.fingerpay.terminal.data.WalletRequest

class DemoTest {
    private val ali = Party("Ali K.", "K7QM2XPD")
    private val waiting = Stage.Approval("50.00", "r2", setOf("old"))
    private fun shop(requests: List<String>, vararg moves: Pair<String, String>) = DemoWallet(
        AccountProfile("merchant", "", "", "", "", "", "", "", true), "0", "PKR", true, "SH9PSH9P", "0", "0",
        moves.map { (id, amount) -> WalletActivity(id, "transfer", ali.name, ali, null, amount, "0", "") },
        requests.map { WalletRequest(it, false, "50.00", ali, "") }, emptyList(),
    )

    @Test fun practicePaymentsStayExactAndNeverOverdraw() {
        assertEquals("4749.50", PRETEND[0].pay("250.50")!!.balance.toPlainString())
        assertEquals(0, PRETEND[2].pay("40")!!.balance.signum())
        assertNull(PRETEND[2].pay("40.01"))
    }

    @Test fun aChargeIsPaidOnlyWhenItsOwnMoneyArrived() {
        assertNull(approved(shop(listOf("r2"), "old" to "50.00"), waiting, ali.tag))
        assertTrue(approved(shop(emptyList(), "new" to "50.00", "old" to "50.00"), waiting, ali.tag)!!)
        assertFalse(approved(shop(emptyList(), "old" to "50.00"), waiting, ali.tag)!!)
        assertFalse(approved(shop(emptyList(), "new" to "5.00"), waiting, ali.tag)!!)
        assertFalse(approved(shop(emptyList(), "new" to "50.00"), waiting, "SOMEELSE")!!)
    }

    @Test fun aLiveDemoNeedsItsAccounts() {
        assertTrue(DemoState().ready)
        Mode.entries.drop(1).forEach { assertFalse(it.name, DemoState(mode = it).ready) }
        assertFalse(DemoState(mode = Mode.Shop, shop = shop(emptyList())).ready)
        assertTrue(DemoState(mode = Mode.Shop, shop = shop(emptyList()), customer = ali).ready)
    }
}
