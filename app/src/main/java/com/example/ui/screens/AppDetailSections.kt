package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AppDomainStatsEntity
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.HostDisplayFormatter
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SmallBadge
import com.example.ui.common.formatBytes
import com.example.ui.common.formatRelativeTime
import com.example.ui.common.formatTimestamp
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.RowStatStyle

@Composable
internal fun ConnectedStatBlock(
    label: String,
    value: String,
    valueColor: Color,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = RowStatStyle,
                color = valueColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun AppDetailQuickActionRow(
    isBlocked: Boolean,
    isDeepCapture: Boolean,
    onToggleBlock: () -> Unit,
    onToggleDeepCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (isBlocked) {
            Button(
                onClick = onToggleBlock,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("toolbar_block_app"),
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_unblock_app),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            FilledTonalButton(
                onClick = onToggleBlock,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("toolbar_block_app"),
            ) {
                Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_block_app),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Button(
            onClick = onToggleDeepCapture,
            colors = if (isDeepCapture) {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("toolbar_deep_capture"),
        ) {
            Icon(Icons.Outlined.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isDeepCapture) {
                    stringResource(R.string.action_stop_deep)
                } else {
                    stringResource(R.string.action_deep_capture)
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppDomainRow(
    idx: Int,
    count: Int,
    dom: AppDomainStatsEntity,
    isDomainBlocked: Boolean,
    onToggleBlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val friendlyLabel = HostDisplayFormatter.friendlyServiceLabel(dom.domain)
    val protoLabel = if (dom.lastProtocol.isNotBlank()) {
        HostDisplayFormatter.formatProtocolLabel(dom.lastProtocol, 0)
    } else {
        ""
    }
    val hitsText = stringResource(R.string.label_hits_count, dom.hitCount)
    val blockedText = if (dom.blockedCount > 0) {
        " • ${stringResource(R.string.label_blocked_count, dom.blockedCount)}"
    } else ""
    val protoPrefix = if (protoLabel.isNotBlank()) "$protoLabel • " else ""

    SegmentedListItem(
        index = idx,
        count = count,
        headline = {
            Text(
                text = dom.domain,
                style = MonoCodeStyle,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Text(
                    text = "$protoPrefix$hitsText$blockedText • ${formatRelativeTime(dom.lastSeenAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val hasBadges = isDomainBlocked ||
                    friendlyLabel != null ||
                    (dom.countryCode.isNotBlank() && dom.countryCode != "LAN") ||
                    (dom.bytesSent + dom.bytesReceived > 0L)
                if (hasBadges) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isDomainBlocked) {
                            SmallBadge(
                                text = stringResource(R.string.badge_blocked),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        if (friendlyLabel != null) {
                            SmallBadge(
                                text = friendlyLabel,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        if (dom.countryCode.isNotBlank() && dom.countryCode != "LAN") {
                            SmallBadge(
                                text = dom.countryCode,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (dom.bytesSent + dom.bytesReceived > 0L) {
                            val bytesSummary = buildString {
                                if (dom.bytesSent > 0L) append("↑${formatBytes(dom.bytesSent)}")
                                if (dom.bytesReceived > 0L) {
                                    if (isNotEmpty()) append(" ")
                                    append("↓${formatBytes(dom.bytesReceived)}")
                                }
                            }
                            Text(
                                text = bytesSummary,
                                style = RowStatStyle,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }
            }
        },
        trailingContent = {
            FilledTonalIconButton(
                onClick = onToggleBlock,
                modifier = Modifier.testTag("toggle_domain_block_${dom.id}"),
            ) {
                Icon(
                    imageVector = if (isDomainBlocked) Icons.Outlined.CheckCircle else Icons.Outlined.Block,
                    contentDescription = if (isDomainBlocked) {
                        stringResource(R.string.action_unblock_domain)
                    } else {
                        stringResource(R.string.action_block_domain)
                    },
                    tint = if (isDomainBlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
        },
        modifier = modifier,
    )
}

@Composable
internal fun AppRequestRow(
    idx: Int,
    count: Int,
    flow: TrafficFlowEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isError = flow.isPinnedError || flow.statusCode >= 400
    val statusText = if (flow.isPinnedError) "PIN" else flow.statusCode.toString()

    SegmentedListItem(
        index = idx,
        count = count,
        onClick = onClick,
        headline = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SmallBadge(
                    text = flow.method.ifBlank { "REQ" },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = flow.host.ifBlank { "unknown" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (flow.path.isNotBlank() && flow.path != "/") {
                    Text(
                        text = flow.path,
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${flow.protocol} • ${formatTimestamp(flow.timestamp)} • ↑${formatBytes(flow.bytesSent)} ↓${formatBytes(flow.bytesReceived)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = {
            SmallBadge(
                text = statusText,
                containerColor = if (isError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        },
        modifier = modifier,
    )
}
