package moe.shizuku.manager.shell

import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.View
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import kotlinx.coroutines.launch
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.Helps
import moe.shizuku.manager.R
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.ktx.defaultRotaryBehavior
import moe.shizuku.manager.ktx.rotarySafeBehavior
import moe.shizuku.manager.ktx.toAnnotatedString
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.ui.theme.WearAppTheme
import moe.shizuku.manager.utils.CustomTabsHelper
import androidx.core.text.HtmlCompat
import rikka.insets.*
import kotlin.math.roundToInt

class ShellTutorialActivity : AppActivity() {

    companion object {

        private val SH_NAME = "rish"
        private val DEX_NAME = "rish_shizuku.dex"
    }

    private val openDocumentsTree =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
            if (tree == null) return@registerForActivityResult

            val cr = contentResolver
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val child =
                DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

            cr.query(
                child,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use {
                while (it.moveToNext()) {
                    val id = it.getString(0)
                    val name = it.getString(1)
                    if (name == SH_NAME || name == DEX_NAME) {
                        DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, id))
                    }
                }
            }

            fun writeToDocument(name: String) {
                DocumentsContract.createDocument(contentResolver, doc, "application/octet-stream", name)?.runCatching {
                    cr.openOutputStream(this)?.let { assets.open(name).copyTo(it) }
                }
            }

            writeToDocument(SH_NAME)
            writeToDocument(DEX_NAME)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            ShellTutorialWatchContent()
        }
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    private fun ShellTutorialWatchContent() {
        val scrollState = rememberTransformingLazyColumnState()
        val coroutineScope = rememberCoroutineScope()
        val focusRequester = remember { FocusRequester() }
        val context = LocalContext.current

        WearAppTheme {
            ScreenScaffold(
                scrollState = scrollState,
                scrollIndicator = { ScrollIndicator(scrollState) },
                modifier = Modifier.fillMaxSize()
            ) {
                TransformingLazyColumn(
                    state = scrollState,
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(focusRequester),
                    rotaryScrollableBehavior = if (AppConfig.isMiWatch5Mode) rotarySafeBehavior(scrollState) else defaultRotaryBehavior(scrollState),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 48.dp)
                ) {
                    item {
                        ListHeader {
                            Text(
                                text = stringResource(R.string.home_terminal_title),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    item {
                        val shName = "<font face=\"monospace\">$SH_NAME</font>"
                        TitleCard(
                            onClick = { CustomTabsHelper.launchUrlOrCopy(context, Helps.RISH.get()) },
                            title = { Text(stringResource(R.string.action_about)) },
                            subtitle = { 
                                Text(
                                    text = getString(R.string.rish_description, shName).toHtml(HtmlCompat.FROM_HTML_MODE_LEGACY).toAnnotatedString()
                                ) 
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        val shName = "<font face=\"monospace\">$SH_NAME</font>"
                        val dexName = "<font face=\"monospace\">$DEX_NAME</font>"
                        TitleCard(
                            onClick = { openDocumentsTree.launch(null) },
                            title = { Text("1. " + stringResource(R.string.terminal_export_files)) },
                            subtitle = { 
                                Column {
                                    Text(text = getString(R.string.terminal_tutorial_1, shName, dexName).toHtml().toAnnotatedString())
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = stringResource(R.string.terminal_tutorial_1_description),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Button(
                                        onClick = { openDocumentsTree.launch(null) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(stringResource(R.string.terminal_export_files))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        val shName = "<font face=\"monospace\">$SH_NAME</font>"
                        TitleCard(
                            onClick = {},
                            title = { Text("2. " + getString(R.string.terminal_tutorial_2, "").replace("  ", " ").trim()) },
                            subtitle = {
                                Text(
                                    text = getString(
                                        R.string.terminal_tutorial_2_description,
                                        "Termux",
                                        "<font face=\"monospace\">PKG</font>",
                                        "<font face=\"monospace\">com.termux</font>",
                                        "<font face=\"monospace\">com.termux</font>",
                                    ).toHtml().toAnnotatedString()
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        val shName = "<font face=\"monospace\">$SH_NAME</font>"
                        TitleCard(
                            onClick = {},
                            title = { Text("3. " + getString(R.string.terminal_tutorial_3, "").replace("  ", " ").trim()) },
                            subtitle = {
                                Column {
                                    Text(
                                        text = getString(
                                            R.string.terminal_tutorial_3,
                                            "<font face=\"monospace\">sh $SH_NAME</font>",
                                        ).toHtml().toAnnotatedString()
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = getString(
                                            R.string.terminal_tutorial_3_description,
                                            shName, "<font face=\"monospace\">PATH</font>"
                                        ).toHtml().toAnnotatedString(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }
        }
    }
}
