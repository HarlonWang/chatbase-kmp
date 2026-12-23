package wang.harlon.chatbase.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import wang.harlon.chatbase.model.ChatAllowance
import wang.harlon.chatbase.resources.Res
import wang.harlon.chatbase.resources.chat_allowance_low
import wang.harlon.chatbase.resources.chat_allowance_low_dismiss

/**
 * 「月度额度快用完」的提示条，贴在输入框上方，用户关掉为止。
 * 每期只出现这一次，用一闪而过的 Toast 很容易错过；也不用弹窗，因为此刻还能照常使用。
 */
@Composable
internal fun AllowanceNoticeBar(
    allowance: ChatAllowance,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.chat_allowance_low, "${100 - allowance.usedPercent}%"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                allowanceResetText(allowance.resetAt)?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(Res.string.chat_allowance_low_dismiss),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
