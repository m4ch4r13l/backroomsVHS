package com.backrooms.vhs.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.TradeOffer
import com.backrooms.vhs.game.TradeSystem

data class TradeUiState(
    val outpostKey: String,
    val traderName: String,
    val dialogue: String,
    val stairHint: String,
    val stockByOfferId: Map<String, Int>,
    val playerItemCounts: Map<ItemType, Int>,
    val statusMessage: String = "",
    val isOnline: Boolean = false
)

/**
 * 2-panel retro VHS amber/dark barter modal for Level 1 Trader Outposts.
 * Left panel: player's concrete inventory highlighting items accepted in trades.
 * Right panel: the 5 fixed barter offers with per-cycle limited stock badges and 48.dp trade buttons.
 */
@Composable
fun TradeOverlay(
    state: TradeUiState,
    onExecuteTrade: (TradeOffer) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val acceptedItems = TradeSystem.acceptedCostItems()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .safeDrawingPadding()
            .clickable(onClick = onClose)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .fillMaxHeight(0.88f)
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.AccentAmber.copy(alpha = 0.85f), BackroomsUiTheme.PanelShape)
                .clickable(enabled = false) {}
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = "Comerciante del Puesto",
                        tint = BackroomsUiTheme.AccentAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "PUESTO DE TRUEQUE · SEGURO",
                            style = MaterialTheme.typography.titleMedium,
                            color = BackroomsUiTheme.AccentAmber
                        )
                        Text(
                            text = "Stock limitado · Se recarga tras cada apagón",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = BackroomsUiTheme.AccentMint
                        )
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("trade_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cerrar puesto de trueque",
                        tint = BackroomsUiTheme.TextPrimary
                    )
                }
            }

            // Dialogue + Stair hint bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.ChipShape)
                    .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.ChipShape)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "«${state.dialogue}»",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                    color = BackroomsUiTheme.TextPrimary
                )
                if (state.stairHint.isNotBlank()) {
                    Text(
                        text = state.stairHint,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = BackroomsUiTheme.AccentMint
                    )
                }
            }

            if (state.statusMessage.isNotBlank()) {
                Text(
                    text = state.statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = BackroomsUiTheme.AccentMustard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BackroomsUiTheme.AccentAmber.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            // 2-Panel Split Body
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // LEFT PANEL: Player inventory (highlighting items accepted for barter)
                Column(
                    modifier = Modifier
                        .weight(0.38f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "TU MOCHILA (TRUEQUE)",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.AccentMustard
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val sortedItems = acceptedItems.sortedByDescending { state.playerItemCounts[it] ?: 0 }
                        items(sortedItems, key = { it.id }) { item ->
                            val qty = state.playerItemCounts[item] ?: 0
                            val hasAny = qty > 0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (hasAny) BackroomsUiTheme.AccentAmber.copy(alpha = 0.12f)
                                        else Color.Transparent,
                                        BackroomsUiTheme.ChipShape
                                    )
                                    .border(
                                        1.dp,
                                        if (hasAny) BackroomsUiTheme.AccentAmber.copy(alpha = 0.55f)
                                        else BackroomsUiTheme.BorderMuted.copy(alpha = 0.35f),
                                        BackroomsUiTheme.ChipShape
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ItemIcon(
                                    item = item,
                                    contentDescription = item.displayName,
                                    size = 20.dp
                                )
                                Text(
                                    text = item.displayName,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                    color = if (hasAny) BackroomsUiTheme.TextPrimary else BackroomsUiTheme.TextMuted,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "×$qty",
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp),
                                    color = if (hasAny) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.TextMuted
                                )
                            }
                        }
                    }
                }

                // RIGHT PANEL: 5 Fixed Trader Offers
                Column(
                    modifier = Modifier
                        .weight(0.62f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "OFERTAS DISPONIBLES (5)",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.AccentAmber
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        items(TradeSystem.OFFERS, key = { it.id }) { offer ->
                            val stock = state.stockByOfferId[offer.id] ?: 0
                            val canAfford = offer.costs.all { (item, need) ->
                                (state.playerItemCounts[item] ?: 0) >= need
                            }
                            val enabled = stock > 0 && canAfford

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                    .border(
                                        1.dp,
                                        if (enabled) BackroomsUiTheme.AccentAmber.copy(alpha = 0.72f)
                                        else BackroomsUiTheme.BorderMuted.copy(alpha = 0.45f),
                                        BackroomsUiTheme.SlotShape
                                    )
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val rewardItem = offer.outputs.firstOrNull()?.item
                                if (rewardItem != null) {
                                    ItemIcon(
                                        item = rewardItem,
                                        contentDescription = rewardItem.displayName,
                                        size = 28.dp,
                                        highlighted = enabled
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "RECIBES: ${offer.rewardLabel()}",
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp),
                                            color = BackroomsUiTheme.AccentMint,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = if (stock > 0) "STOCK $stock/${offer.maxStockPerCycle}" else "AGOTADO",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = if (stock > 0) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.AccentRed,
                                            modifier = Modifier
                                                .background(
                                                    if (stock > 0) BackroomsUiTheme.AccentAmber.copy(alpha = 0.14f)
                                                    else BackroomsUiTheme.AccentRed.copy(alpha = 0.16f),
                                                    RoundedCornerShape(3.dp)
                                                )
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "COSTE: ${offer.costLabel()}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                        color = if (canAfford) BackroomsUiTheme.TextPrimary else BackroomsUiTheme.TextMuted,
                                        maxLines = 1
                                    )
                                }

                                Button(
                                    onClick = { onExecuteTrade(offer) },
                                    enabled = enabled,
                                    shape = RoundedCornerShape(5.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BackroomsUiTheme.AccentAmber,
                                        contentColor = BackroomsUiTheme.BgVoid,
                                        disabledContainerColor = BackroomsUiTheme.PanelBg,
                                        disabledContentColor = BackroomsUiTheme.TextMuted
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("trade_offer_btn_${offer.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SwapHoriz,
                                        contentDescription = "Intercambiar ${offer.title}",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "CAMBIAR",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
