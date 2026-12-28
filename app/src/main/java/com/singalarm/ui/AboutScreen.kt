package com.singalarm.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.R

private const val feedbackEmail = "F_bearing@outlook.com"
private const val releasesUrl = "https://github.com/wexhale/SingAlarm/releases"
private const val issuesUrl = "https://github.com/wexhale/SingAlarm/issues"

internal enum class AboutDocument(@StringRes val titleRes: Int) {
    UserAgreement(R.string.about_doc_user_agreement),
    PrivacyPolicy(R.string.about_doc_privacy_policy),
    ThirdPartySharing(R.string.about_doc_third_party_sharing),
    OpenSourceLicenses(R.string.about_doc_open_source)
}

internal sealed interface DocumentBlock {
    data class Meta(val text: String) : DocumentBlock
    data class Heading(val text: String) : DocumentBlock
    data class Subheading(val text: String) : DocumentBlock
    data class Bullet(val text: String) : DocumentBlock
    data class Paragraph(val text: String) : DocumentBlock
}

internal fun parseStructuredDocument(raw: String): List<DocumentBlock> {
    val blocks = mutableListOf<DocumentBlock>()
    val paragraph = mutableListOf<String>()
    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            blocks.add(DocumentBlock.Paragraph(paragraph.joinToString("\n")))
            paragraph.clear()
        }
    }
    for (line in raw.replace("\r\n", "\n").lines()) {
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> flushParagraph()
            trimmed.startsWith("META:") -> {
                flushParagraph()
                blocks.add(DocumentBlock.Meta(trimmed.removePrefix("META:").trim()))
            }
            trimmed.startsWith("### ") -> {
                flushParagraph()
                blocks.add(DocumentBlock.Subheading(trimmed.removePrefix("### ").trim()))
            }
            trimmed.startsWith("## ") -> {
                flushParagraph()
                blocks.add(DocumentBlock.Heading(trimmed.removePrefix("## ").trim()))
            }
            trimmed.startsWith("- ") -> {
                flushParagraph()
                blocks.add(DocumentBlock.Bullet(trimmed.removePrefix("- ").trim()))
            }
            else -> paragraph.add(trimmed)
        }
    }
    flushParagraph()
    return blocks
}

private enum class AboutItem(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val document: AboutDocument? = null
) {
    CheckUpdate(R.string.about_item_check_update, SingAlarmIcons.Refresh),
    UserAgreement(R.string.about_doc_user_agreement, SingAlarmIcons.Article, AboutDocument.UserAgreement),
    PrivacyPolicy(R.string.about_doc_privacy_policy, SingAlarmIcons.Lock, AboutDocument.PrivacyPolicy),
    ThirdPartySharing(R.string.about_doc_third_party_sharing, SingAlarmIcons.Share, AboutDocument.ThirdPartySharing),
    OpenSourceLicenses(R.string.about_doc_open_source, SingAlarmIcons.Description, AboutDocument.OpenSourceLicenses),
    ContactUs(R.string.about_item_contact_us, SingAlarmIcons.Email)
}

@Composable
internal fun AboutHeader(title: String = stringResource(R.string.about_header_title), back: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SmoothIconButton(onClick = back) {
            Icon(SingAlarmIcons.ChevronLeft, stringResource(R.string.common_back), Modifier.size(SingAlarmIconSize.TopBarBack))
        }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun AboutScreen(onOpenDocument: (AboutDocument) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull()?.takeIf { it.isNotBlank() }
    }
    var showContactSheet by rememberSaveable { mutableStateOf(false) }
    var fallbackLink by remember { mutableStateOf<Pair<String, String>?>(null) }
    val colors = MaterialTheme.colorScheme

    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val shape = RoundedCornerShape(23)
            val glow = Color(0xFFACE5E8)
            Image(
                painter = painterResource(R.drawable.about_clock),
                contentDescription = null,
                modifier = Modifier.fillMaxWidth(0.2f).aspectRatio(1f)
                    .shadow(3.dp, shape, clip = false, ambientColor = glow, spotColor = glow)
                    .clip(shape)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "SingAlarm",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Surface(shape = RoundedCornerShape(50), color = colors.secondaryContainer) {
                Text(
                    version?.let { stringResource(R.string.about_version, it) } ?: stringResource(R.string.about_version_unknown),
                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.about_tagline),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp),
                color = colors.primary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.about_description),
                Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
    Spacer(Modifier.height(20.dp))
    Surface(shape = MaterialTheme.shapes.large, color = colors.surface) {
        Column {
            AboutItem.values().forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 56.dp))
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) {
                        when {
                            item == AboutItem.CheckUpdate -> {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releasesUrl)))
                                } catch (_: ActivityNotFoundException) {
                                    fallbackLink = context.getString(R.string.about_no_browser_title) to releasesUrl
                                }
                            }
                            item == AboutItem.ContactUs -> showContactSheet = true
                            item.document != null -> onOpenDocument(item.document)
                        }
                    }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(item.icon, null, tint = colors.primary)
                    Text(stringResource(item.labelRes), Modifier.weight(1f))
                    if (item == AboutItem.CheckUpdate && version != null) {
                        Text(
                            "v$version",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Icon(SingAlarmIcons.ChevronRight, null, tint = colors.onSurfaceVariant)
                }
            }
        }
    }

    fallbackLink?.let { (title, url) ->
        AlertDialog(
            onDismissRequest = { fallbackLink = null },
            title = { Text(title) },
            text = { Text(url) },
            confirmButton = {
                SmoothTextButton(onClick = {
                    clipboard.setText(AnnotatedString(url))
                    Toast.makeText(context, context.getString(R.string.about_link_copied_toast), Toast.LENGTH_SHORT).show()
                    fallbackLink = null
                }) { Text(stringResource(R.string.about_copy_link)) }
            },
            dismissButton = {
                SmoothTextButton(onClick = { fallbackLink = null }, accent = false) { Text(stringResource(R.string.common_close)) }
            }
        )
    }

    if (showContactSheet) {
        ContactSheet(
            version = version,
            onDismiss = { showContactSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactSheet(version: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.about_item_contact_us), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            }
            Text(
                stringResource(R.string.about_contact_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )
            ContactChannelCard(
                icon = SingAlarmIcons.Email,
                title = stringResource(R.string.about_contact_email_title),
                detail = feedbackEmail,
                primaryLabel = stringResource(R.string.about_contact_send_email),
                onPrimary = {
                    val verLabel = version ?: context.getString(R.string.about_version_unknown)
                    val subject = Uri.encode(context.getString(R.string.about_contact_email_subject, verLabel))
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$feedbackEmail?subject=$subject"))
                        )
                    } catch (_: ActivityNotFoundException) {
                        clipboard.setText(AnnotatedString(feedbackEmail))
                        Toast.makeText(context, context.getString(R.string.about_contact_no_email_client_toast), Toast.LENGTH_SHORT).show()
                    }
                },
                onCopy = {
                    clipboard.setText(AnnotatedString(feedbackEmail))
                    Toast.makeText(context, context.getString(R.string.about_contact_email_copied_toast), Toast.LENGTH_SHORT).show()
                }
            )
            ContactChannelCard(
                icon = SingAlarmIcons.BugReport,
                title = "GitHub Issues",
                detail = issuesUrl,
                primaryLabel = stringResource(R.string.about_contact_open_web),
                onPrimary = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(issuesUrl)))
                    } catch (_: ActivityNotFoundException) {
                        clipboard.setText(AnnotatedString(issuesUrl))
                        Toast.makeText(context, context.getString(R.string.about_contact_no_browser_copied_toast), Toast.LENGTH_SHORT).show()
                    }
                },
                onCopy = {
                    clipboard.setText(AnnotatedString(issuesUrl))
                    Toast.makeText(context, context.getString(R.string.about_link_copied_toast), Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

@Composable
private fun ContactChannelCard(
    icon: ImageVector,
    title: String,
    detail: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    onCopy: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, null, tint = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmoothButton(
                    onClick = onPrimary,
                    colors = ButtonDefaults.filledTonalButtonColors()
                ) { Text(primaryLabel) }
                SmoothOutlinedButton(onClick = onCopy) { Text(stringResource(R.string.common_copy)) }
            }
        }
    }
}

@Composable
internal fun AboutDocumentScreen(document: AboutDocument) {
    val context = LocalContext.current
    val resources = context.resources
    val assets = context.assets
    val colors = MaterialTheme.colorScheme
    val blocks = remember(document, context) {
        when (document) {
            AboutDocument.UserAgreement ->
                parseStructuredDocument(resources.openRawResource(R.raw.legal_user_agreement).bufferedReader().use { it.readText() })
            AboutDocument.PrivacyPolicy ->
                parseStructuredDocument(resources.openRawResource(R.raw.legal_privacy_policy).bufferedReader().use { it.readText() })
            AboutDocument.ThirdPartySharing ->
                parseStructuredDocument(resources.openRawResource(R.raw.legal_third_party_sharing).bufferedReader().use { it.readText() })
            AboutDocument.OpenSourceLicenses -> buildList {
                val documents: List<Pair<String, String?>> = listOf(
                    "SingAlarm-Apache-2.0.txt" to "SingAlarm · Apache License 2.0",
                    "SingAlarm-NOTICE.txt" to "SingAlarm · NOTICE",
                    "Components.txt" to context.getString(R.string.about_oss_components_heading),
                    "Notices.txt" to context.getString(R.string.about_oss_notices_heading),
                    "Oxanium-OFL.txt" to "Oxanium 2.000 · SIL Open Font License 1.1",
                )
                for ((file, heading) in documents) {
                    if (heading != null) add(DocumentBlock.Heading(heading))
                    if (file == "SingAlarm-Apache-2.0.txt") {
                        add(DocumentBlock.Meta("Copyright 2026 wexhale and SingAlarm contributors"))
                    }
                    assets.open("licenses/$file").bufferedReader().use { reader ->
                        reader.readText().trim().split("\n\n").forEach { chunk ->
                            val text = chunk.trim()
                            if (text.isNotEmpty()) add(DocumentBlock.Paragraph(text))
                        }
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(blocks) { block ->
            when (block) {
                is DocumentBlock.Meta -> Text(
                    block.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant
                )
                is DocumentBlock.Heading -> Text(
                    block.text,
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                is DocumentBlock.Subheading -> Text(
                    block.text,
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                is DocumentBlock.Bullet -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "•",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primary,
                        lineHeight = 22.sp
                    )
                    Text(
                        block.text,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        lineHeight = 22.sp
                    )
                }
                is DocumentBlock.Paragraph -> Text(
                    block.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    lineHeight = 22.sp
                )
            }
        }
    }
}
