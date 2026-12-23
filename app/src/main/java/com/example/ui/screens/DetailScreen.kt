package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.LocalResumeEntity
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.ui.components.EditorialTitleText
import com.example.ui.components.ManhwaCoverImage

/**
 * Detail screen mirroring the central showcase phone in the reference:
 * warm cream hero backdrop, floating corner back & heart buttons, editorial title + chapter subtitle,
 * normalized genres with raw tag inspector, horizontal chapter/offline scroller,
 * and floating terracotta CTA bar at the bottom.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    manhwa: ManhwaItem,
    chapters: List<ChapterSummary>,
    resumePos: LocalResumeEntity?,
    onBack: () -> Unit,
    onLoadDetail: (ManhwaItem) -> Unit,
    onToggleFavorite: (ManhwaItem) -> Unit,
    onStartOrResumeReader: (ManhwaItem, String?) -> Unit,
    onDownloadChapter: (ManhwaItem, ChapterSummary) -> Unit,
    onDeleteManhwa: (String) -> Unit
) {
    BackHandler { onBack() }
    LaunchedEffect(manhwa.id) { onLoadDetail(manhwa) }

    var showRawTagsDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            // Hero cover framed on soft warm cream backdrop
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    ManhwaCoverImage(
                        coverUrl = manhwa.coverUrl,
                        contentDescription = manhwa.title,
                        modifier = Modifier
                            .padding(top = 56.dp, bottom = 22.dp)
                            .size(width = 186.dp, height = 258.dp)
                            .shadow(14.dp, RoundedCornerShape(20.dp)),
                        cornerRadius = 20
                    )

                    // Floating top bar buttons (48dp safe touch targets)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .align(Alignment.TopCenter),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                                .testTag("detail_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Kembali",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = {
                                    onDeleteManhwa(manhwa.id)
                                    onBack()
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Hapus manhwa",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                            IconButton(
                                onClick = { onToggleFavorite(manhwa) },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                                    .testTag("detail_favorite_button")
                            ) {
                                Icon(
                                    imageVector = if (manhwa.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Favorit",
                                    tint = if (manhwa.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Floating status/rating pill mirroring "460 kcal" in reference
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 14.dp)
                    ) {
                        Text(
                            text = if (manhwa.rating > 0) "★ %.1f · %s".format(manhwa.rating, manhwa.statusEnum().label)
                            else manhwa.statusEnum().label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Editorial title + chapter count + normalized genres + synopsis
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    EditorialTitleText(
                        primary = manhwa.title,
                        secondary = "${chapters.size.coerceAtLeast(manhwa.totalChapters.toInt())} bab"
                    )

                    Text(
                        text = buildString {
                            if (manhwa.author.isNotBlank()) append("Oleh ${manhwa.author} · ")
                            append("Sumber: ${manhwa.sourceNames.joinToString(", ").ifBlank { "Manual" }}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        manhwa.effectiveGenres().forEach { genre ->
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clickable { showRawTagsDialog = true }
                            ) {
                                Text(
                                    text = genre,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        if (manhwa.rawTags.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(50.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { showRawTagsDialog = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                                    Text("Tag asli", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    Text(
                        text = manhwa.synopsis.ifBlank { "Belum ada sinopsis untuk judul ini." },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                    )
                }
            }

            // Horizontal Chapter & Offline Download Cards (mirroring "Add to order" row)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Daftar bab & mode offline",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 22.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(chapters.take(20), key = { it.id }) { ch ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .width(142.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { onStartOrResumeReader(manhwa, ch.id) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Bab ${if (ch.number % 1.0 == 0.0) ch.number.toInt() else ch.number}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        IconButton(
                                            onClick = { onDownloadChapter(manhwa, ch) },
                                            modifier = Modifier.testTag("download_chapter_${ch.id}")
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(30.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (ch.offlineSaved) MaterialTheme.colorScheme.tertiary
                                                        else MaterialTheme.colorScheme.primary
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (ch.offlineSaved) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                                    contentDescription = "Unduh offline ${ch.title}",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Bottom Apricot CTA Bar mirroring "$5.90 Add to cart"
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 22.dp, vertical = 14.dp)
        ) {
            Button(
                onClick = { onStartOrResumeReader(manhwa, resumePos?.chapterId) },
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .shadow(8.dp, RoundedCornerShape(20.dp))
                    .testTag("detail_read_cta")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.MenuBook, contentDescription = null)
                        Text(
                            text = if (resumePos != null) "Hal ${resumePos.lastPageIndex + 1}/${resumePos.totalPages}" else "Siap dibaca",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Text(
                        text = if (resumePos != null) "Lanjutkan · ${resumePos.chapterTitle}" else "Mulai Membaca",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }

    if (showRawTagsDialog) {
        AlertDialog(
            onDismissRequest = { showRawTagsDialog = false },
            title = { Text("Normalisasi Tag Lintas Situs") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Genre Kanonikal (Terpadu): ${manhwa.normalizedGenres.joinToString(", ").ifBlank { "Belum dinormalisasi AI" }}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Tag Mentah Situs Asal: ${manhwa.rawTags.joinToString(", ").ifBlank { "Tidak ada" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showRawTagsDialog = false }) { Text("Tutup") }
            }
        )
    }
}
