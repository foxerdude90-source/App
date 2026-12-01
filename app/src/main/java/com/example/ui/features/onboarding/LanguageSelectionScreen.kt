package com.example.ui.features.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.i18n.AppLanguage
import com.example.core.i18n.AppLanguageCatalog
import com.example.core.i18n.AppLocalization
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperCyanSoft
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun LanguageSelectionScreen(
    state: AppStartupUiState,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancelFromSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.isOpenedFromSettings) {
        BackHandler { onCancelFromSettings() }
    }

    // Live instant preview in the user's currently selected language (including RTL flip for Arabic/Urdu!)
    val previewStrings = AppLocalization.stringsFor(state.pendingLanguage)
    val previewDirection = if (state.pendingLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides previewDirection) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(StudioSnow)
                .testTag("language_selection_screen"),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
            ) {
                // Header Section
                Surface(
                    color = StudioWhite,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (state.isOpenedFromSettings) {
                                    IconButton(
                                        onClick = onCancelFromSettings,
                                        modifier = Modifier.testTag("language_back_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                            contentDescription = "Back",
                                            tint = InkObsidian,
                                        )
                                    }
                                } else {
                                    Image(
                                        painter = painterResource(id = R.drawable.clipper_logo),
                                        contentDescription = "Clipper logo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp)),
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Clipper",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = InkObsidian,
                                    )
                                    Text(
                                        text = previewStrings.changeAnytimeHint,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkSlate,
                                    )
                                }
                            }

                            Surface(
                                color = ClipperIndigoSoft,
                                shape = CircleShape,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Translate,
                                        contentDescription = null,
                                        tint = ClipperIndigo,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = state.pendingLanguage.shortCode,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = ClipperIndigo,
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = previewStrings.chooseLanguageTitle,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = previewStrings.chooseLanguageSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }

                        OutlinedTextField(
                            value = state.languageSearchQuery,
                            onValueChange = onSearchQueryChange,
                            placeholder = {
                                Text(
                                    text = previewStrings.searchLanguageHint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Outlined.Search, contentDescription = null, tint = InkSlate)
                            },
                            trailingIcon = {
                                if (state.languageSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { onSearchQueryChange("") }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = InkSlate)
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = StudioSnow,
                                unfocusedContainerColor = StudioSnow,
                                focusedBorderColor = ClipperIndigo,
                                unfocusedBorderColor = StudioBorder,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("language_search_input"),
                        )
                    }
                }
                HorizontalDivider(thickness = 0.75.dp, color = StudioBorder)

                // Scrollable Featured Strip + All 26 Languages Grid
                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    val columns = if (maxWidth >= 600.dp) 3 else 2
                    val filtered = state.filteredLanguages
                    val rows = filtered.chunked(columns)

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("language_list"),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (state.languageSearchQuery.isBlank()) {
                            item(key = "featured_header") {
                                Text(
                                    text = previewStrings.featuredLanguagesLabel,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                            }
                            item(key = "featured_strip") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    AppLanguageCatalog.featuredLanguages.forEach { lang ->
                                        val isSelected = lang.tag == state.pendingLanguage.tag
                                        FeaturedLanguageChip(
                                            language = lang,
                                            selected = isSelected,
                                            onClick = { onSelectLanguage(lang) },
                                        )
                                    }
                                }
                            }
                            item(key = "all_header") {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${previewStrings.allLanguagesLabel} (${AppLanguageCatalog.allLanguages.size})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                            }
                        }

                        if (rows.isEmpty()) {
                            item(key = "empty_search") {
                                Surface(
                                    color = StudioWhite,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, StudioBorder),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Translate,
                                            contentDescription = null,
                                            tint = InkSlate,
                                            modifier = Modifier.size(32.dp),
                                        )
                                        Text(
                                            text = previewStrings.noLanguagesFound,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = InkSlate,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(rows.size, key = { idx -> rows[idx].joinToString("_") { it.tag } }) { rowIdx ->
                                val rowItems = rows[rowIdx]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    rowItems.forEach { lang ->
                                        LanguageGridCard(
                                            language = lang,
                                            selected = lang.tag == state.pendingLanguage.tag,
                                            isSystemDefault = lang.tag == state.systemDetectedLanguage.tag,
                                            systemBadgeText = previewStrings.systemDetectedBadge,
                                            onClick = { onSelectLanguage(lang) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(columns - rowItems.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        item(key = "bottom_spacer") {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }

                // Sticky Bottom Continue / Apply CTA Bar
                HorizontalDivider(thickness = 0.75.dp, color = StudioBorder)
                Surface(
                    color = StudioWhite,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    color = ClipperEmeraldSoft,
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = previewStrings.selectedBadge.uppercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = ClipperEmerald,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                                Text(
                                    text = "${state.pendingLanguage.nativeName} (${state.pendingLanguage.englishName})",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = InkObsidian,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Button(
                            onClick = onConfirm,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ClipperIndigo,
                                contentColor = StudioWhite,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("language_continue_button"),
                        ) {
                            Text(
                                text = if (state.isOpenedFromSettings) {
                                    previewStrings.applyLanguageAction
                                } else {
                                    previewStrings.continueAction
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedLanguageChip(
    language: AppLanguage,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) ClipperIndigo else StudioWhite,
        animationSpec = tween(180),
        label = "feat_bg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) ClipperIndigo else StudioBorder,
        animationSpec = tween(180),
        label = "feat_border",
    )
    Surface(
        color = bg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .testTag("featured_lang_${language.tag}")
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = language.scriptGlyph,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (selected) Color(0xFFA5F3FC) else ClipperIndigo,
            )
            Text(
                text = language.nativeName,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) StudioWhite else InkObsidian,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LanguageGridCard(
    language: AppLanguage,
    selected: Boolean,
    isSystemDefault: Boolean,
    systemBadgeText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) ClipperIndigoSoft else StudioWhite,
        animationSpec = tween(180),
        label = "card_bg",
    )
    val stroke by animateColorAsState(
        targetValue = if (selected) ClipperIndigo else StudioBorder,
        animationSpec = tween(180),
        label = "card_stroke",
    )

    Surface(
        color = bg,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (selected) 1.5.dp else 0.75.dp, stroke),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .testTag("lang_card_${language.tag}")
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) {
                                Brush.linearGradient(listOf(ClipperIndigo, ClipperCyan))
                            } else {
                                Brush.linearGradient(listOf(StudioSnow, ClipperIndigoSoft.copy(alpha = 0.6f)))
                            },
                        ),
                ) {
                    Text(
                        text = language.scriptGlyph,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (selected) StudioWhite else ClipperIndigo,
                        maxLines = 1,
                    )
                }

                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Selected",
                        tint = ClipperIndigo,
                        modifier = Modifier.size(20.dp),
                    )
                } else if (isSystemDefault) {
                    Surface(color = ClipperCyanSoft, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = systemBadgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ClipperCyan,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else if (language.isRtl) {
                    Surface(color = StudioSnow, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "RTL",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = InkSlate,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = language.nativeName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = InkObsidian,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${language.englishName} • ${language.regionLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSlate,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
