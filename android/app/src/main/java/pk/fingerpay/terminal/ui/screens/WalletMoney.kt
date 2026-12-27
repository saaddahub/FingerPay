package pk.fingerpay.terminal.ui.screens

import pk.fingerpay.terminal.data.ApiException
import pk.fingerpay.terminal.data.OfflineException
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The wallet's money and text rules, the same as the web's wallet-money.ts. Amounts are exact decimals, never floats.

fun money(value: String): BigDecimal = value.trimEnd('.').ifEmpty { "0" }.toBigDecimal()

/** Unsigned, grouped, two decimals: "-1234.5" -> "1,234.50". */
fun pkr(value: BigDecimal): String = String.format(Locale.US, "%,.2f", value.abs())
fun pkr(value: String): String = pkr(money(value))

/** What pressing a keypad key does to the amount being typed. */
fun press(value: String, key: String): String {
    if (key == "back") return value.dropLast(1)
    if (key == ".") return if ('.' in value) value else value.ifEmpty { "0" } + "."
    val next = if (value == "0") key else value + key
    return if (Regex("""\d{1,6}(\.\d{0,2})?""").matches(next)) next else value
}

/** A FingerPay ID as typed or pasted: spaces and look-alike characters (0, 1, I, O) dropped. */
fun cleanTag(typed: String) = typed.uppercase(Locale.US).filter { it in "23456789ABCDEFGHJKLMNPQRSTUVWXYZ" }.take(8)
/** A mobile number as typed or pasted, kept as 03001234567: "+92 300 1234567" loses its country code. */
fun cleanPhone(typed: String): String {
    val digits = typed.filter { it in '0'..'9' }.removePrefix("00")
    return (if (digits.startsWith("92")) "0" + digits.drop(2) else digits).take(11)
}
fun showTag(tag: String) = if (tag.length > 4) "${tag.take(4)} ${tag.drop(4)}" else tag

fun whenText(iso: String): String =
    DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.UK).withZone(ZoneId.of("Asia/Karachi")).format(Instant.parse(iso))

/** [spends]: no answer or a server fault leaves a payment's outcome unknown; a retry reuses its key, so it is safe. */
fun walletError(e: Throwable?, spends: Boolean = false): String = when {
    spends && (e is OfflineException || (e is ApiException && e.status >= 500)) -> "We couldn't confirm the payment. Try again: you won't be charged twice."
    e is OfflineException -> "No connection. Check your internet and try again."
    e !is ApiException -> "Something went wrong. Try again."
    e.status == 402 -> "You don't have enough balance for this."
    e.status == 423 -> "This wallet is frozen, so no money can move."
    e.status == 429 -> "Too many tries. Wait a while, then try again."
    e.status >= 500 -> "Something went wrong on our side. Try again."
    else -> e.message ?: "Something went wrong. Try again."
}
