package app.justread.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun WelcomeScreen(onSamples: () -> Unit, onEmpty: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Column(Modifier.widthIn(max = 480.dp)) {
            Text("只看书", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(18.dp))
            Text(
                "在字里行间\n遇见更宽的世界",
                style = MaterialTheme.typography.headlineLarge,
                fontFamily = FontFamily.Serif,
                lineHeight = 40.sp,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "一个安静的阅读空间。不必先登录。先体验会放上三本公版节选，也可以从空书架开始。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(28.dp))
            Button(onClick = onSamples, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text("先体验一下")
            }
            TextButton(onClick = onEmpty, modifier = Modifier.fillMaxWidth()) {
                Text("使用空书架")
            }
        }
    }
}
