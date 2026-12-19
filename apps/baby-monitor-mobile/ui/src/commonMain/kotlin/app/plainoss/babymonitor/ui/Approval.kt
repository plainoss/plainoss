package app.plainoss.babymonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plainoss.babymonitor.pairing.PairingVia
import app.plainoss.babymonitor.session.ParentRequest
import app.plainoss.babymonitor.ui.res.Res
import app.plainoss.babymonitor.ui.res.*
import org.jetbrains.compose.resources.stringResource

/**
 * Baby phone: "Anna's iPhone wants to listen", with Allow and Deny. Nobody hears this nursery without it; the hint
 * says how the phone got here (the QR code, or the code that was typed), and the number must be the one that phone
 * shows while it waits, so the phone allowed is the one in the user's hand.
 */
@Composable
fun ParentRequestCard(request: ParentRequest, onAllow: () -> Unit, onDeny: () -> Unit, modifier: Modifier = Modifier) {
    val name = friendlyName(request.name) ?: stringResource(Res.string.approve_someone)
    val check = checkNumberText(request.check)
    Card(modifier.semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite }, color = Bm.c.surface2) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(BmIcon.EAR, Bm.c.accent, 26.dp)
            Text(stringResource(Res.string.approve_title, name), style = MaterialTheme.typography.titleMedium, color = Bm.c.fg)
        }
        Body(stringResource(Res.string.approve_body))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Bm.c.bg)
                .padding(vertical = 12.dp, horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                check,
                style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 4.sp, fontWeight = FontWeight.Bold),
                color = Bm.c.accent,
                textAlign = TextAlign.Center,
            )
        }
        Body(stringResource(Res.string.approve_check, check), color = Bm.c.fg)
        Small(stringResource(if (request.via == PairingVia.CODE) Res.string.approve_via_code else Res.string.approve_via_qr))
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(Res.string.approve_deny), onDeny, Modifier.weight(1f))
            PrimaryButton(stringResource(Res.string.approve_allow), onAllow, Modifier.weight(1f))
        }
    }
}

/** The check number as shown on both phones: "47 21". */
fun checkNumberText(check: String): String = check.chunked(2).joinToString(" ")

/**
 * Parent phone: joined, now the baby phone must allow it. It shows [check], which the baby phone's request shows
 * too. Calm: nothing to do here but wait.
 */
@Composable
fun WaitingForApproval(check: String, modifier: Modifier = Modifier, onCancel: (() -> Unit)? = null) {
    Column(
        modifier.padding(24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BreathingDot(Bm.c.accent)
        Text(stringResource(Res.string.wait_title), style = MaterialTheme.typography.titleMedium, color = Bm.c.fg, textAlign = TextAlign.Center)
        Box(
            Modifier
                .clip(RoundedCornerShape(18.dp))
                .background(Bm.c.surface)
                .padding(horizontal = 28.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                checkNumberText(check),
                style = MaterialTheme.typography.displayMedium.copy(letterSpacing = 4.sp, fontWeight = FontWeight.Bold),
                color = Bm.c.accent,
                textAlign = TextAlign.Center,
            )
        }
        Small(stringResource(Res.string.wait_body), align = TextAlign.Center)
        onCancel?.let { TextLink(stringResource(Res.string.cancel), it, color = Bm.c.muted) }
    }
}

