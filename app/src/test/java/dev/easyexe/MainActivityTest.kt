package dev.easyexe

import androidx.activity.compose.setContent
import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.easyexe.data.TargetRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h360dp-land-mdpi")
class MainActivityTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun tap(label: String) = compose.onNodeWithText(label).performClick()

    private fun awaitText(label: String) {
        try {
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (error: ComposeTimeoutException) {
            println(compose.onRoot().printToString())
            throw error
        }
    }

    @Test fun greyKeyboardSendsOneShotModifiersAndShortcuts() {
        val received = mutableListOf<List<Int>>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    dev.easyexe.ui.WindowsKeyboard { key, mods -> received.add(mods.toList() + key) }
                }
            }
            tap("Shift")
            tap("A")
            tap("a")
            tap("Fn")
            tap("Ctrl+S")
            tap("Alt+F4")
            compose.waitForIdle()
            assertEquals(listOf(listOf(50, 38), listOf(38), listOf(37, 39), listOf(64, 70)), received)
        }
    }

    @Test fun unsupportedAbiShowsDiagnosticsWithoutPretendingToRun() {
        org.robolectric.shadows.ShadowBuild.setSupportedAbis(arrayOf("x86_64"))
        ActivityScenario.launch(MainActivity::class.java).use {
            awaitText("Nenhum arquivo importado")
            tap("CONFIG")
            compose.onNodeWithText("TESTAR ARM64").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
            compose.onNodeWithText("Requer processo ARM64.", substring = true).assertExists()
            compose.onNodeWithText("Box64 ou FEX", substring = true).assertExists()
            compose.onNodeWithText("TESTAR x86-64").assertDoesNotExist()
            compose.onNodeWithText("TESTAR DYNAREC").assertDoesNotExist()
            compose.onNodeWithText("TESTAR WINE").assertDoesNotExist()
            compose.onNodeWithText("VERIFICAR ATUALIZAÇÕES").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("ABRIR RELEASE").assertDoesNotExist()
            compose.onNodeWithText("EXPORTAR RELATÓRIO").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("VER LOGS").performScrollTo()
            tap("VER LOGS")
            awaitText("Execução Windows simulada")
            compose.onNodeWithText("exit=42").assertDoesNotExist()
        }
    }

    @Test fun importFromDocumentPickerAndRequestShortcut() {
        val uri = Uri.parse("content://documents/42")
        Robolectric.buildContentProvider(DocumentProvider::class.java).create("documents")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { "sample".byteInputStream() }
        val manager = context.getSystemService(ShortcutManager::class.java)!!
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitText("Nenhum arquivo importado")
            tap("INSTALAR")
            tap("SELECIONAR ARQUIVO")
            scenario.onActivity {
                val activity = shadowOf(it)
                val picker = activity.nextStartedActivityForResult.intent
                assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.action)
                activity.receiveResult(picker, Activity.RESULT_OK, Intent().setData(uri))
            }
            awaitText("Importado · sample.EXE")
            tap("ATALHO NA HOME")
            val target = TargetRepository(context.filesDir).load().targets.single()
            val shortcut = manager.pinnedShortcuts.single()
            assertEquals(target.id, shortcut.id)
            assertEquals(target.id, shortcut.intent!!.getStringExtra("target_id"))
            assertEquals(MainActivity::class.java.name, shortcut.intent!!.component!!.className)
        }
    }

    @Test fun shortcutSelectsCorrectItemAndActionsUpdateUi() {
        val repo = TargetRepository(context.filesDir)
        repo.load()
        val first = repo.importFile("editor.exe") { "sample".byteInputStream() }.targets.first()
        repo.importFile("setup.msi") { "sample".byteInputStream() }
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .putExtra("target_id", first.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MainActivity>(intent).use {
            awaitText("Atalho aberto · editor.exe")
            compose.onNodeWithText("CONSOLE X64").performScrollTo().assertIsDisplayed().performClick()
            awaitText("Executar código Windows real?")
            tap("CANCELAR")
            compose.onNodeWithText("EXECUTAR").performScrollTo().assertIsDisplayed().performClick()
            awaitText("exit=0")
            awaitText("SIMULADO")
            tap("CONFIG/PERFIL")
            tap("x64")
            tap("SALVAR")
            awaitText("SAFE · x64")
            tap("DEVEASY")
            compose.onNodeWithText("Workspace", substring = true).assertExists()
            tap("CONFIG")
            tap("OPTIMIZED")
            tap("LOGS")
            awaitText("Novo padrão · OPTIMIZED")
            awaitText("exit=0")
            tap("LIMPAR")
            awaitText("Nenhum evento")
            tap("INSTALADOS")
            tap("DELETAR")
            compose.onAllNodesWithText("DELETAR").onLast().performClick()
            awaitText("Removido · editor.exe")
            assertEquals("setup.msi", repo.load().targets.single().name)
        }
    }
}

class DocumentProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ) = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
        addRow(arrayOf("sample.EXE"))
    }

    override fun getType(uri: Uri) = "application/octet-stream"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
}
