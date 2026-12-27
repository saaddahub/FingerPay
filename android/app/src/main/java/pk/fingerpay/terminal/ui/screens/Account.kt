package pk.fingerpay.terminal.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pk.fingerpay.terminal.BuildConfig
import pk.fingerpay.terminal.UiState
import pk.fingerpay.terminal.data.Party
import pk.fingerpay.terminal.data.WalletResult
import pk.fingerpay.terminal.ui.components.Coin
import pk.fingerpay.terminal.ui.theme.Fp
import pk.fingerpay.terminal.ui.theme.Type

@Composable
fun AccountWalletScreen(
    state: UiState,
    onRefresh: suspend () -> Unit,
    onLookup: suspend (String) -> Result<Party>,
    onAct: suspend (Map<String, String>) -> Result<WalletResult>,
    onSignOut: () -> Unit,
) {
    val account = state.account ?: return
    val wallet = account.wallet ?: return
    if (wallet.profile.accountType == BuildConfig.ACCOUNT_TYPE) return WalletScreen(account.email, wallet, onRefresh, onLookup, onAct, onSignOut)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Coin(Modifier.size(44.dp), color = Fp.ink)
        Text("Open FingerPay ${wallet.profile.accountType.replaceFirstChar { it.uppercase() }}", style = Type.title, color = Fp.ink)
        Text("This account belongs in the other app. Sign out here and use the matching app.", style = Type.body, color = Fp.ink2)
        TextButton(onClick = onSignOut) { Text("Sign out", color = Fp.ink) }
    }
}
