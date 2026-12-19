package br.cardex.app.feature.achievements

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.cardex.app.core.format.Formatters
import br.cardex.app.core.ui.appContainer
import br.cardex.app.core.ui.theme.MonoLabel
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AchievementsScreen(onBack: () -> Unit) {
    val container = appContainer()
    val progress by remember { container.garage.observeProgress() }.collectAsStateWithLifecycle(initialValue = null)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Conquistas") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        val p = progress ?: return@Scaffold
        val sorted = p.achievements.sortedWith(compareByDescending<br.cardex.app.domain.game.AchievementEngine.AchievementProgress> { it.unlocked }
            .thenByDescending { it.progress.toFloat() / it.achievement.target })
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "${p.achievements.count { it.unlocked }} de ${p.achievements.size} desbloqueadas",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(sorted, key = { it.achievement.id }) { a ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(
                                if (a.unlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (a.unlocked) Icons.Filled.EmojiEvents else Icons.Outlined.Lock, null,
                                tint = if (a.unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.achievement.title, style = MaterialTheme.typography.titleSmall)
                            Text(a.achievement.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (a.unlocked) {
                                p.achievementUnlockedAt[a.achievement.id]?.let {
                                    Text(
                                        "Desbloqueada em ${Formatters.date(Instant.ofEpochMilli(it))}",
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                            } else {
                                LinearProgressIndicator(
                                    progress = { a.progress.toFloat() / a.achievement.target },
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                )
                                Text("${a.progress}/${a.achievement.target}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("+${a.achievement.reward}", style = MonoLabel, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
