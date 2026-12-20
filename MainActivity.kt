package com.hajal.water

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

class MainActivity : ComponentActivity() {

    private var pending: ((Result<String>) -> Unit)? = null

    private val launcher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            val cb = pending
            pending = null
            try {
                val r = Identity.getAuthorizationClient(this)
                    .getAuthorizationResultFromIntent(res.data)
                val t = r.accessToken
                if (t != null) cb?.invoke(Result.success(t))
                else cb?.invoke(Result.failure(Exception("لم يتم الحصول على الصلاحية")))
            } catch (e: Exception) {
                cb?.invoke(Result.failure(e))
            }
        }

    /** تسجيل الدخول بحساب Google وطلب صلاحية Google Sheets */
    fun signIn(cb: (Result<String>) -> Unit) {
        pending = cb
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(SheetsApi.SCOPE)))
            .build()
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) {
                    launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                } else {
                    val t = r.accessToken
                    val c = pending
                    pending = null
                    if (t != null) c?.invoke(Result.success(t))
                    else c?.invoke(Result.failure(Exception("لم يتم الحصول على الصلاحية")))
                }
            }
            .addOnFailureListener {
                val c = pending
                pending = null
                c?.invoke(Result.failure(it))
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) { App(this@MainActivity) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(act: MainActivity) {
    var token by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tabs by remember { mutableStateOf<List<String>>(emptyList()) }
    var current by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)

    fun login() {
        error = null
        act.signIn { r ->
            r.onSuccess { token = it }
                .onFailure { error = it.message ?: "فشل تسجيل الدخول" }
        }
    }

    LaunchedEffect(Unit) { login() }

    LaunchedEffect(token) {
        val t = token ?: return@LaunchedEffect
        try {
            tabs = withContext(Dispatchers.IO) { SheetsApi.tabs(t) }
            if (current == null) current = tabs.firstOrNull()
        } catch (e: AuthException) {
            token = null
        } catch (e: Exception) {
            error = e.message
        }
    }

    val t = token
    if (t == null) {
        LoginScreen(error) { login() }
        return
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    "نوافذ المشروع",
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleMedium
                )
                LazyColumn {
                    items(tabs) { name ->
                        NavigationDrawerItem(
                            label = { Text(name) },
                            selected = name == current,
                            onClick = {
                                current = name
                                scope.launch { drawer.close() }
                            },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(current ?: "مشروع2026م") },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "القائمة")
                        }
                    }
                )
            }
        ) { pad ->
            val tab = current
            if (tab != null) {
                SheetScreen(tab, t, Modifier.padding(pad)) {
                    token = null
                    error = "انتهت الجلسة، سجّل الدخول من جديد"
                }
            } else {
                Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error != null) Text(error!!) else CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
fun LoginScreen(error: String?, onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("مشروع2026م", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text("إدارة مشروع المياه")
        Spacer(Modifier.height(24.dp))
        Button(onClick = onLogin) { Text("تسجيل الدخول بحساب Google") }
        if (error != null) {
            Spacer(Modifier.height(16.dp))
            Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun SheetScreen(tab: String, token: String, modifier: Modifier, onAuthFail: () -> Unit) {
    var rows by remember(tab) { mutableStateOf<List<SheetRow>>(emptyList()) }
    var loading by remember(tab) { mutableStateOf(true) }
    var error by remember(tab) { mutableStateOf<String?>(null) }
    var query by remember(tab) { mutableStateOf("") }
    var editing by remember(tab) { mutableStateOf<SheetRow?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current

    LaunchedEffect(tab, reload) {
        loading = true
        error = null
        try {
            rows = withContext(Dispatchers.IO) { SheetsApi.rows(tab, token) }
        } catch (e: AuthException) {
            onAuthFail()
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }

    // صف العناوين: الصف الأكثر امتلاءً ضمن أول 15 صفاً
    val header = remember(rows) {
        rows.take(15).maxByOrNull { r -> r.cells.count { it.isNotBlank() } }
    }
    val shown = remember(rows, query) {
        if (query.isBlank()) rows
        else rows.filter { r -> r.cells.any { it.contains(query, ignoreCase = true) } }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("بحث") }
            )
            TextButton(onClick = { reload++ }) { Text("تحديث") }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null -> Text(error!!, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            shown.isEmpty() -> Text("لا توجد بيانات", Modifier.padding(16.dp))
            else -> LazyColumn {
                items(shown, key = { it.index }) { row ->
                    Card(
                        onClick = { editing = row },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "صف ${row.index + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                row.cells.filter { it.isNotBlank() }.take(10).joinToString(" • "),
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(onClick = { share(ctx, rowText(row, header)) }) {
                                Text("مشاركة / واتساب")
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { row ->
        EditDialog(
            tab = tab, row = row, header = header, token = token,
            onClose = { editing = null },
            onSaved = { editing = null; reload++ },
            onAuthFail = { editing = null; onAuthFail() }
        )
    }
}

private fun columnsOf(row: SheetRow, header: SheetRow?): List<Int> {
    val width = max(row.cells.size, header?.cells?.size ?: 0)
    return (0 until width).filter { c ->
        row.cells.getOrNull(c).orEmpty().isNotBlank() ||
            header?.cells?.getOrNull(c).orEmpty().isNotBlank()
    }
}

private fun labelOf(header: SheetRow?, c: Int): String =
    header?.cells?.getOrNull(c)?.takeIf { it.isNotBlank() } ?: SheetsApi.colName(c)

private fun rowText(row: SheetRow, header: SheetRow?): String =
    columnsOf(row, header)
        .filter { row.cells.getOrNull(it).orEmpty().isNotBlank() }
        .joinToString("\n") { "${labelOf(header, it)}: ${row.cells[it]}" }

private fun share(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(send, "مشاركة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
fun EditDialog(
    tab: String,
    row: SheetRow,
    header: SheetRow?,
    token: String,
    onClose: () -> Unit,
    onSaved: () -> Unit,
    onAuthFail: () -> Unit
) {
    val cols = remember(row) { columnsOf(row, header) }
    val isFormula = { c: Int -> row.formulas.getOrNull(c).orEmpty().startsWith("=") }
    val state = remember(row) {
        mutableStateMapOf<Int, String>().apply {
            cols.forEach { put(it, row.cells.getOrNull(it).orEmpty()) }
        }
    }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = { Text("صف ${row.index + 1}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                cols.forEach { c ->
                    OutlinedTextField(
                        value = state[c].orEmpty(),
                        onValueChange = { state[c] = it },
                        label = { Text(labelOf(header, c), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        readOnly = isFormula(c),
                        supportingText = if (isFormula(c)) ({ Text("محسوبة تلقائياً") }) else null,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                val changes = cols
                    .filter { !isFormula(it) && state[it].orEmpty() != row.cells.getOrNull(it).orEmpty() }
                    .map { Triple(row.index, it, state[it].orEmpty()) }
                if (changes.isEmpty()) {
                    onClose()
                } else {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { SheetsApi.update(tab, changes, token) }
                            onSaved()
                        } catch (e: AuthException) {
                            onAuthFail()
                        } catch (e: Exception) {
                            error = e.message
                            saving = false
                        }
                    }
                }
            }) { Text(if (saving) "جارٍ الحفظ..." else "حفظ") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onClose) { Text("إلغاء") } }
    )
}
