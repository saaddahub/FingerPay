package pk.fingerpay.terminal.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test
import pk.fingerpay.terminal.data.ApiException
import pk.fingerpay.terminal.data.OfflineException

class WalletMoneyTest {
    private fun type(keys: String) = keys.fold("") { v, k -> press(v, k.toString()) }

    @Test fun keypadBuildsOnlyValidAmounts() {
        assertEquals("50", type("0050"))
        assertEquals("0.5", type(".5"))
        assertEquals("12.34", type("12.345"))
        assertEquals("1.23", type("1.2.3"))
        assertEquals("123456", type("12345678"))
        assertEquals("12.", press("12.3", "back"))
    }

    @Test fun amountsStayExact() {
        assertEquals("1,234,567.50", pkr("1234567.5"))
        assertEquals("25.50", pkr("-25.50"))
        assertEquals("0.00", pkr(""))
        assertEquals("12.00", pkr("12."))
    }

    @Test fun idsAreCleaned() {
        assertEquals("K7QM2XPD", cleanTag("k7qm 2xpd"))
        assertEquals("K7QM 2XPD", showTag("K7QM2XPD"))
        assertEquals("ABC", cleanTag("0a1bIOc"))
    }

    @Test fun mobileNumbersKeepOneForm() {
        for (v in listOf("03001234567", "+92 300 1234567", "0092-300-1234567", "0300 123 4567 89")) assertEquals(v, "03001234567", cleanPhone(v))
        assertEquals("03001234567", "923001234567".fold("") { v, k -> cleanPhone(v + k) })
        assertEquals("", cleanPhone("abc"))
    }

    @Test fun anUnconfirmedPaymentSaysRetryIsSafe() {
        val unknown = "We couldn't confirm the payment. Try again: you won't be charged twice."
        assertEquals(unknown, walletError(OfflineException(Exception()), spends = true))
        assertEquals(unknown, walletError(ApiException(503, "X", "x"), spends = true))
        assertEquals("You don't have enough balance for this.", walletError(ApiException(402, "FP402", "x"), spends = true))
    }
}
