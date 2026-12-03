package com.aura.mvp.ui.overlay

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.R
import com.aura.mvp.engine.contracts.ReplyCardCallbacks
import com.aura.mvp.engine.contracts.ReplyCardState
import com.aura.mvp.presentation.theme.AuraPalette
import com.aura.mvp.presentation.theme.Typography

/** Tarjeta de respuestas sugeridas: mismo borde y radios que la confirmación. */
@Composable
internal fun ReplyCardContent(state: ReplyCardState, callbacks: ReplyCardCallbacks) {
    val context = LocalContext.current
    val uiMode = context.resources.configuration.uiMode
    val scheme = remember(uiMode) { AuraPalette.scheme(context) }
    val maxHeight = with(LocalDensity.current) { (context.resources.displayMetrics.heightPixels * 0.70f).toDp() }
    val shape = RoundedCornerShape(20.dp)
    val sections = ReplyCardModel.sections(state)
    val bigText = LocalDensity.current.fontScale > 1.3f

    Box(Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(Color(AuraPalette.withAlpha(scheme.surface, 235)), shape)
                .border(1.dp, Color(scheme.onSurfaceVariant), shape)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
          Column(Modifier.fillMaxWidth()) {
            Header(state, scheme, bigText)
            Spacer(Modifier.size(10.dp))
            Bubble(state, scheme, bigText)
            Spacer(Modifier.size(12.dp))

            if (sections.thinking) {
                StatusRow(ReplyCardTexts.THINKING, scheme) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = Color(scheme.primary),
                        strokeWidth = 3.dp
                    )
                }
            }
            if (sections.listening) {
                StatusRow(ReplyCardTexts.LISTENING, scheme) {
                    Image(
                        painterResource(R.drawable.ic_mic), contentDescription = null,
                        modifier = Modifier.size(28.dp), colorFilter = ColorFilter.tint(Color(scheme.primary))
                    )
                }
            }
            if (sections.sending && state is ReplyCardState.Sending) {
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Text(
                        ReplyCardTexts.SENDING, color = Color(scheme.onSurface),
                        style = Typography.titleMedium
                    )
                    Text(
                        "«${state.text}»", color = Color(scheme.onSurfaceVariant),
                        fontSize = 20.sp, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            if (sections.reason && state is ReplyCardState.NoSuggestions) {
                Text(state.reason, color = Color(scheme.onSurface), fontSize = 20.sp)
            }
            if (sections.replies && state is ReplyCardState.Ready) {
                Text(
                    ReplyCardTexts.REPLY_HEADER, color = Color(scheme.onSurfaceVariant),
                    style = Typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp)
                )
                state.replies.forEach { reply ->
                    CardButton(
                        label = reply, background = scheme.primaryContainer, border = scheme.primary,
                        textColor = scheme.onPrimaryContainer, modifier = Modifier.fillMaxWidth()
                    ) { callbacks.onReplyChosen(reply) }
                }
            }
            if (sections.footer) {
                Spacer(Modifier.size(6.dp))
                CardButton(
                    label = ReplyCardTexts.VOICE, background = scheme.surface, border = scheme.primary,
                    textColor = scheme.onSurface, modifier = Modifier.fillMaxWidth(), micTint = scheme.primary
                ) { callbacks.onVoiceReply() }
                CardButton(
                    label = ReplyCardTexts.NOT_NOW, background = scheme.surface, border = scheme.outline,
                    textColor = scheme.onSurface, modifier = Modifier.fillMaxWidth()
                ) { callbacks.onDismiss() }
            }
          }
            // Último en el árbol semántico: TalkBack lo lee al final.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = callbacks::onDismiss)
                    .semantics { contentDescription = ReplyCardTexts.CLOSE },
                contentAlignment = Alignment.Center
            ) {
                Text("×", color = Color(scheme.onSurface), fontSize = 32.sp, modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }
}

@Composable
private fun Header(state: ReplyCardState, scheme: AuraPalette.Scheme, bigText: Boolean) {
    val chat = state.chat
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .padding(end = 52.dp)
                .semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Color(scheme.secondary)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    ReplyCardModel.initial(chat.contactName), color = Color(scheme.onSecondary),
                    fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clearAndSetSemantics { }
                )
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    chat.contactName, color = Color(scheme.onSurface), style = Typography.titleMedium,
                    maxLines = if (bigText) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis
                )
                Text(chat.appLabel, color = Color(scheme.onSurfaceVariant), fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun Bubble(state: ReplyCardState, scheme: AuraPalette.Scheme, bigText: Boolean) {
    val shown = ReplyCardModel.incomingToShow(state.chat.messages).ifEmpty { listOf(state.chat.lastIncoming) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(scheme.surfaceVariant))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        shown.forEach {
            Text(
                it.text, color = Color(scheme.onSurface), fontSize = 20.sp,
                maxLines = if (bigText) Int.MAX_VALUE else ReplyCardModel.MAX_BUBBLE_LINES, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatusRow(text: String, scheme: AuraPalette.Scheme, icon: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Spacer(Modifier.width(12.dp))
        Text(text, color = Color(scheme.onSurface), style = Typography.titleMedium)
    }
}

@Composable
private fun CardButton(
    label: String,
    background: Int,
    border: Int,
    textColor: Int,
    modifier: Modifier,
    micTint: Int? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.padding(vertical = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .clip(shape)
                .background(Color(background))
                .border(2.dp, Color(border), shape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (micTint != null) {
                Image(
                    painterResource(R.drawable.ic_mic), contentDescription = null,
                    modifier = Modifier.size(28.dp).padding(end = 0.dp),
                    colorFilter = ColorFilter.tint(Color(micTint))
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                label, color = Color(textColor), fontSize = 20.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
        }
    }
}
