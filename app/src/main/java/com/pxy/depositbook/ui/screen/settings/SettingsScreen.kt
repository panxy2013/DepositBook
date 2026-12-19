package com.pxy.depositbook.ui.screen.settings
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.Manifest

import com.pxy.depositbook.util.I18n

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.outlined.Star
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pxy.depositbook.BuildConfig
import com.pxy.depositbook.DepositApp
import com.pxy.depositbook.LockManager
import com.pxy.depositbook.data.backup.AccountDto
import com.pxy.depositbook.data.backup.BackupCodec
import com.pxy.depositbook.data.backup.BackupFile
import com.pxy.depositbook.data.backup.DepositDto
import com.pxy.depositbook.data.backup.SnapshotDto
import com.pxy.depositbook.data.backup.XlsxExporter
import com.pxy.depositbook.data.entity.AssetSnapshot
import com.pxy.depositbook.data.entity.Deposit
import com.pxy.depositbook.data.entity.Profile
import com.pxy.depositbook.data.prefs.OptionsStore
import com.pxy.depositbook.data.prefs.ProductDef
import com.pxy.depositbook.data.model.BankCatalog
import com.pxy.depositbook.data.repo.DepositRepository
import com.pxy.depositbook.ui.components.AccountDeleteDialog
import com.pxy.depositbook.ui.components.AccountNameDialog
import com.pxy.depositbook.ui.components.PatternLock
import com.pxy.depositbook.ui.components.PinLock
import com.pxy.depositbook.ui.components.ProfileAvatar
import com.pxy.depositbook.util.XlsxImporter
import com.pxy.depositbook.worker.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(repository: DepositRepository, onOpenHelp: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val optionsStore = remember { (context.applicationContext as DepositApp).options }
    var banks by remember { mutableStateOf(optionsStore.banks()) }
    var productDefs by remember { mutableStateOf(optionsStore.productDefs()) }
    fun refresh() {
        banks = optionsStore.banks()
        productDefs = optionsStore.productDefs()
    }
    var message by remember { mutableStateOf<String?>(null) }
    var privacyDefaultOn by remember { mutableStateOf(optionsStore.privacyDefault()) }
    // 状态提醒：Toast 立即可见 + 页面底部横幅留痕
    fun showStatus(text: String) {
        message = text
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
    }

    // 多账户管理
    val accounts = repository.accounts
    val profiles by accounts.profiles.collectAsStateWithLifecycle()
    val currentProfileId by accounts.currentId.collectAsStateWithLifecycle()
    var newAccountDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    var deletingProfile by remember { mutableStateOf<Profile?>(null) }
    var pendingAvatarProfileId by remember { mutableStateOf<Long?>(null) }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val pid = pendingAvatarProfileId
        pendingAvatarProfileId = null
        if (uri != null && pid != null) {
            scope.launch {
                showStatus(if (accounts.setAvatarFromUri(pid, uri)) I18n.s("头像已更新", "Avatar updated")
                else I18n.s("头像设置失败", "Failed to set avatar"))
            }
        }
    }
    var showClearDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importingKind by remember { mutableStateOf("") }

    fun handleImport(uri: Uri, kind: String) {
        importing = true
        importingKind = kind
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@withContext null
                    when (kind) {
                        "json" -> {
                            val backup = BackupCodec.decodeBackup(text.toString(Charsets.UTF_8))
                                ?: return@withContext null
                            fun toDeposit(dto: DepositDto, profileId: Long) = Deposit(
                                profileId = profileId,
                                accountName = dto.accountName,
                                owner = dto.owner,
                                productName = dto.productName,
                                principal = dto.principal,
                                annualRate = dto.annualRate,
                                startDate = dto.startDate,
                                endDate = dto.endDate,
                                termDays = dto.termDays,
                                note = dto.note,
                                isActive = dto.isActive,
                                createdAt = dto.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis(),
                            )
                            val deposits = if (backup.accounts.isNotEmpty()) {
                                // v2 多账户备份：按账户名建立映射，逐账户导入
                                backup.accounts.flatMap { acc ->
                                    val pid = repository.accounts.ensureProfile(acc.name.ifBlank {
                                        I18n.s("导入账户", "Imported account")
                                    }, acc.sortOrder)
                                    acc.deposits.map { toDeposit(it, pid) }
                                }
                            } else {
                                // v1 / 旧数组：全部导入当前账户
                                backup.deposits.map { toDeposit(it, repository.accounts.currentId.value) }
                            }
                            val snapshots = if (backup.snapshots.isEmpty()) emptyList() else {
                                val profileByName = repository.accounts.profiles.value.associate { it.name to it.id }
                                backup.snapshots.filter { it.day.isNotBlank() }.map { s ->
                                    val pid = if (backup.accounts.isNotEmpty()) {
                                        profileByName[s.profileName]
                                            ?: backup.accounts.firstOrNull { it.name == s.profileName }?.let {
                                                repository.accounts.ensureProfile(it.name.ifBlank {
                                                    I18n.s("导入账户", "Imported account")
                                                }, it.sortOrder)
                                            }
                                            ?: repository.accounts.currentId.value
                                    } else repository.accounts.currentId.value
                                    AssetSnapshot(
                                        profileId = pid,
                                        day = s.day,
                                        totalPrincipal = s.totalPrincipal,
                                        totalInterest = s.totalInterest,
                                        totalValue = s.totalValue,
                                        activeCount = s.activeCount,
                                        recordedAt = s.recordedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                                        manual = s.manual,
                                    )
                                }
                            }
                            ImportBundle(deposits, 0, "JSON", snapshots)
                        }
                        else -> {
                            val all = XlsxImporter.parseAll(text)
                            if (all.isEmpty()) ImportBundle(emptyList(), 0, "Excel")
                            else {
                                val existing = repository.accounts.profiles.value.map { it.name }.toSet()
                                val bySheet = all.size > 1 && all.any { it.sheetName in existing }
                                val deposits = if (bySheet) {
                                    // 每个 sheet 一个账户（sheet 名 = 账户昵称）
                                    all.flatMap { r ->
                                        val pid = repository.accounts.ensureProfile(r.sheetName)
                                        r.deposits.map { it.copy(profileId = pid) }
                                    }
                                } else {
                                    // 单 sheet 或不认识的 sheet 名：全部导入当前账户
                                    all.flatMap { r -> r.deposits.map { it.copy(profileId = repository.accounts.currentId.value) } }
                                }
                                ImportBundle(deposits, all.sumOf { it.skippedRows }, "Excel")
                            }
                        }
                    }
                } catch (e: Exception) {
                    null
                }
            }
            importing = false
            if (result == null || result.deposits.isEmpty()) {
                showStatus(if (kind == "json") {
                    I18n.s("导入失败：JSON 格式不正确或没有数据", "Import failed: invalid JSON or no data")
                } else {
                    I18n.s("导入失败：未识别到「总账」表头或数据", "Import failed: “General Ledger” header not recognized")
                })
            } else {
                result.deposits.forEach { repository.save(it) }
                result.snapshots.forEach { repository.importSnapshot(it) }
                val snapPart = if (result.snapshots.isNotEmpty()) {
                    I18n.s("、${result.snapshots.size} 条本金变化记录", " and ${result.snapshots.size} principal history records")
                } else ""
                val skipPart = if (result.skipped > 0) I18n.s("，跳过 ${result.skipped} 条", ", skipped ${result.skipped} rows") else ""
                repository.addLog(
                    "IMPORT",
                    I18n.s("从 ${result.source} 导入 ${result.deposits.size} 笔存款", "Imported ${result.deposits.size} deposits from ${result.source}") +
                            snapPart + skipPart
                )
                showStatus(I18n.s("从 ${result.source} 成功导入 ${result.deposits.size} 笔存款", "Imported ${result.deposits.size} deposits from ${result.source}") + snapPart)
            }
        }
    }

    val xlsxPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) handleImport(uri, "xlsx")
    }

    val jsonPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) handleImport(uri, "json")
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(I18n.s("设置", "Settings"), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))

        SettingsGroup(I18n.s("使用教学", "Tutorial")) {
            SettingsItem(
                icon = { Icon(Icons.Outlined.School, null) },
                title = I18n.s("使用教学", "Tutorial"),
                subtitle = I18n.s("分板块讲解工作流程，可填充示例数据边看边学", "Section-by-section guide with demo data to explore"),
                onClick = onOpenHelp,
            )
        }

        SettingsGroup(I18n.s("账户", "Accounts")) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                // 当前账户（点头像可换头像）
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(
                        profile = profiles.firstOrNull { it.id == currentProfileId },
                        accounts = accounts,
                        size = 40.dp,
                        modifier = androidx.compose.ui.Modifier.clickable {
                            pendingAvatarProfileId = currentProfileId
                            LockManager.suspend()
                            avatarPicker.launch("image/*")
                        },
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            profiles.firstOrNull { it.id == currentProfileId }?.name ?: "",
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            I18n.s("点击头像可更换自定义头像", "Tap the avatar to set a custom photo"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                // 全部账户列表：重命名 / 删除
                profiles.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            (if (p.id == currentProfileId) "● " else "○ ") + p.name,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { accounts.switchTo(p.id) }) {
                            Text(if (p.id == currentProfileId) I18n.s("当前", "Current") else I18n.s("切换", "Switch"))
                        }
                        IconButton(onClick = { editingProfile = p }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.Edit, I18n.s("重命名", "Rename"), modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { deletingProfile = p }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.Delete, I18n.s("删除账户", "Delete account"), modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // 新建账户
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        I18n.s("删除账户前请先导出备份", "Export a backup before deleting an account"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { newAccountDialog = true }) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(I18n.s("新建账户", "New account"))
                    }
                }
            }
        }

        SecuritySection()

        SettingsGroup(I18n.s("隐私", "Privacy")) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(I18n.s("总览默认隐藏金额", "Hide amounts on Home by default"))
                        Text(
                            I18n.s("开启后进入总览页默认显示 ***，点右上角眼睛可随时切换", "When on, Home shows *** by default; tap the eye icon to toggle"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = privacyDefaultOn,
                        onCheckedChange = { checked ->
                            privacyDefaultOn = checked
                            optionsStore.setPrivacyDefault(checked)
                            message = if (checked) I18n.s("已开启默认隐藏金额", "Hide-by-default: on") else I18n.s("已关闭默认隐藏金额", "Hide-by-default: off")
                        },
                    )
                }
            }
        }

        SettingsGroup(I18n.s("导入", "Import")) {
            SettingsItem(
                icon = { Icon(Icons.Outlined.UploadFile, null) },
                title = I18n.s("从 Excel 导入", "Import from Excel"),
                subtitle = I18n.s("选择账本 .xlsx，多账户时每个账户 sheet 自动导入", "Pick a .xlsx; with multiple accounts each sheet is imported per account"),
                onClick = {
                    LockManager.suspend()
                    xlsxPicker.launch(
                        arrayOf(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel",
                            "*/*",
                        )
                    )
                },
            )
            SettingsItem(
                icon = { Icon(Icons.Outlined.UploadFile, null) },
                title = I18n.s("从 JSON 导入", "Import from JSON"),
                subtitle = I18n.s("恢复本 App 导出的备份文件", "Restore a backup exported by this app"),
                onClick = {
                    LockManager.suspend()
                    jsonPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
            )
        }

        SettingsGroup(I18n.s("导出", "Export")) {
            SettingsItem(
                icon = { Icon(Icons.Outlined.FileDownload, null) },
                title = I18n.s("导出 Excel（.xlsx）", "Export Excel (.xlsx)"),
                subtitle = I18n.s("生成「总账」表格，可直接用 Excel 打开", "Generates a “General Ledger” sheet, openable in Excel"),
                onClick = {
                    scope.launch {
                        val path = exportXlsx(context, repository)
                        showStatus(if (path != null) I18n.s("导出成功，已保存到 $path", "Exported to $path") else I18n.s("导出失败", "Export failed"))
                    }
                },
            )
            SettingsItem(
                icon = { Icon(Icons.Outlined.FileDownload, null) },
                title = I18n.s("导出 JSON 备份", "Export JSON backup"),
                subtitle = I18n.s("包含全部存款与日志，可再次导入", "Contains all deposits and logs; re-importable"),
                onClick = {
                    scope.launch {
                        val path = exportJson(context, repository)
                        showStatus(if (path != null) I18n.s("导出成功，已保存到 $path", "Exported to $path") else I18n.s("导出失败", "Export failed"))
                    }
                },
            )
            SettingsItem(
                icon = { Icon(Icons.Outlined.Share, null) },
                title = I18n.s("通过微信等分享导出", "Share export (WeChat etc.)"),
                subtitle = I18n.s("将 Excel 或 JSON 分享到微信、邮件等", "Share the Excel or JSON via WeChat, email, etc."),
                onClick = { showShareDialog = true },
            )
            SettingsItem(
                icon = { Icon(Icons.Outlined.Storage, null) },
                title = I18n.s("清空数据", "Clear all data"),
                subtitle = I18n.s("删除所有存款与日志，不可恢复", "Delete all deposits and logs. Irreversible."),
                onClick = { showClearDialog = true },
            )
        }

        SettingsGroup(I18n.s("提醒", "Reminders")) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                var remindDays by remember { mutableStateOf(optionsStore.reminderDays()) }
                var notifGranted by remember {
                    mutableStateOf(
                        if (Build.VERSION.SDK_INT < 33) true
                        else ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                if (!notifGranted && Build.VERSION.SDK_INT >= 33) {
                    SettingsItem(
                        icon = { Icon(Icons.Outlined.NotificationsOff, null) },
                        title = I18n.s("通知权限未开启", "Notifications are off"),
                        subtitle = I18n.s("到期提醒需要通知权限，点此去系统设置开启", "Enable notifications in system settings to get reminders"),
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
                                )
                            }
                        },
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(I18n.s("到期提醒", "Maturity reminders"))
                        Text(
                            I18n.s("每天自动检查：存款到期前 $remindDays 天开始提醒", "Checked daily: reminder starts $remindDays days before maturity"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row {
                        TextButton(onClick = {
                            remindDays = (remindDays - 5).coerceIn(1, 365)
                            optionsStore.setReminderDays(remindDays)
                            ReminderScheduler.schedule(context)
                        }) { Text("−") }
                        Text("$remindDays ${I18n.s("天", "d")}", fontWeight = FontWeight.Medium)
                        TextButton(onClick = {
                            remindDays = (remindDays + 5).coerceIn(1, 365)
                            optionsStore.setReminderDays(remindDays)
                            ReminderScheduler.schedule(context)
                        }) { Text("+") }
                    }
                }
                SettingsItem(
                    icon = { Icon(Icons.Outlined.Notifications, null) },
                    title = I18n.s("立即按当前设置检查一次", "Check now with current settings"),
                    subtitle = I18n.s("马上按以上天数重新安排每日检查", "Reschedule the daily check with the current days"),
                    onClick = {
                        ReminderScheduler.schedule(context)
                        showStatus(I18n.s("已安排每日到期检查（提前 $remindDays 天）", "Daily maturity check scheduled ($remindDays days ahead)"))
                    },
                )
            }
        }

        SettingsGroup(I18n.s("选项维护", "Options")) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        I18n.s("银行名称默认留空，可从已有存款导入", "Bank list starts empty; import from existing deposits"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            optionsStore.resetToDefaults()
                            refresh()
                            showStatus(I18n.s("已恢复默认选项", "Options reset to defaults"))
                        }
                    ) { Text(I18n.s("恢复默认", "Reset")) }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val all = repository.getAllOnce()
                                val removed = optionsStore.removedBanks().toSet()
                                val bankSet = banks.toMutableSet()
                                all.forEach { d ->
                                    val name = d.accountName
                                    // 跳过：内置银行目录已有的名称 + 用户主动删除过的银行，避免重复/复活
                                    if (!name.isNullOrBlank() && !BankCatalog.isBuiltIn(name) && name !in removed) bankSet.add(name)
                                }
                                val imported = bankSet.count { it !in banks }
                                bankSet.forEach { if (it !in banks) optionsStore.addBank(it) }
                                // 产品：按名称汇总；同名存款存期一致则带出默认存期，允许修改存期
                                val existing = productDefs.associateBy { it.name }
                                all.groupBy { it.productName?.trim().orEmpty() }
                                    .filterKeys { it.isNotBlank() }
                                    .forEach { (name, rows) ->
                                        if (!existing.containsKey(name) && optionsStore.products().none { it == name }) {
                                            val terms = rows.mapNotNull { it.termDays }.distinct()
                                            val def = when (terms.size) {
                                                1 -> ProductDef(name, terms.first().toLong(), true)
                                                else -> ProductDef(name, null, true)
                                            }
                                            optionsStore.addProductDef(def)
                                        }
                                    }
                                refresh()
                                if (imported > 0) {
                                    showStatus(I18n.s("已从已有存款导入选项：新增 $imported 个银行", "Options imported: $imported new bank(s)"))
                                } else {
                                    showStatus(I18n.s("已从已有存款导入选项：没有新增（内置银行已跳过）", "Options imported: nothing new (built-in banks skipped)"))
                                }
                            }
                        }
                    ) { Text(I18n.s("从已有存款导入", "Import from deposits")) }
                }
            }
            OptionsSection(
                title = I18n.s("银行名称", "Banks"),
                items = banks,
                onAdd = {
                    optionsStore.addBank(it)
                    refresh()
                },
                onRemove = {
                    optionsStore.removeBank(it)
                    refresh()
                },
                onRename = { old, new ->
                    scope.launch {
                        val rows = repository.renameAccount(old, new)
                        optionsStore.renameBank(old, new)
                        refresh()
                        showStatus(I18n.s("已重命名为「$new」，同步 $rows 条存款记录", "Renamed to “$new”; updated $rows deposits"))
                    }
                },
                placeholder = I18n.s("新增银行名称", "New bank name"),
            )
            ProductOptionsSection(
                defs = productDefs,
                onAdd = { def ->
                    optionsStore.addProductDef(def)
                    refresh()
                },
                onUpdate = { def ->
                    optionsStore.addProductDef(def) // 同名覆盖
                    refresh()
                },
                onRemove = {
                    optionsStore.removeProduct(it)
                    refresh()
                },
                onRename = { old, new ->
                    optionsStore.renameProduct(old, new)
                    refresh()
                },
                onReset = {
                    optionsStore.setProductDefs(OptionsStore.DEFAULT_PRODUCT_DEFS)
                    refresh()
                    showStatus(I18n.s("产品名称已恢复默认", "Products reset to defaults"))
                },
            )
        }

        SettingsGroup(I18n.s("语言 Language", "Language 语言")) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(I18n.s("显示语言", "Display language"))
                        Text(
                            I18n.s("中英文可随时切换，界面立即生效", "Switch anytime; applies instantly"),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row {
                        TextButton(onClick = { I18n.switchTo(I18n.ZH); message = I18n.s("已切换为中文", "Switched to Chinese") }) {
                            Text(if (I18n.isZh) "● 中文" else "中文")
                        }
                        TextButton(onClick = { I18n.switchTo(I18n.EN); message = I18n.s("已切换为英文", "Switched to English") }) {
                            Text(if (!I18n.isZh) "● English" else "English")
                        }
                    }
                }
            }
        }

        SettingsGroup(I18n.s("关于", "About")) {
            Column(Modifier.padding(16.dp)) {
                Text(I18n.s("存款账本 v${BuildConfig.VERSION_NAME}", "DepositBook v${BuildConfig.VERSION_NAME}"), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    I18n.s(
                        "本地离线存储，数据只保存在本机。",
                        "Local offline storage; data stays on this device only.",
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val mailContext = LocalContext.current
                Text(
                    I18n.s("问题反馈请发邮件到 23831644@qq.com", "Feedback email: 23831644@qq.com"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        try {
                            mailContext.startActivity(
                                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:23831644@qq.com"))
                            )
                        } catch (e: Exception) {
                            showStatus(I18n.s("未找到邮件应用，邮箱：23831644@qq.com", "No email app found; contact 23831644@qq.com"))
                        }
                    },
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable {
                        try {
                            mailContext.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://github.com/panxy2013/DepositBook"),
                                )
                            )
                        } catch (e: Exception) {
                            showStatus("github.com/panxy2013/DepositBook")
                        }
                    },
                ) {
                    Icon(
                        Icons.Outlined.Star,
                        null,
                        tint = Color(0xFFF5A623),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        I18n.s("GitHub：github.com/panxy2013/DepositBook", "GitHub: github.com/panxy2013/DepositBook"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    I18n.s("觉得好用的话，欢迎在 GitHub 点个 Star ⭐ 支持一下", "If you find it useful, a GitHub Star means a lot ⭐"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (importing) {
            Text(I18n.s("正在导入…", "Importing…"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        message?.let {
            Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(I18n.s("确认清空所有数据？", "Clear all data?")) },
            text = { Text(I18n.s("此操作不可恢复，请确保已导出备份。", "This cannot be undone. Make sure you have exported a backup.")) },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    scope.launch {
                        repository.clearAllData()
                        showStatus(I18n.s("已清空", "Cleared"))
                    }
                }) { Text(I18n.s("清空", "Clear"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text(I18n.s("取消", "Cancel")) }
            },
        )
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text(I18n.s("分享到微信等", "Share to WeChat etc.")) },
            text = { Text(I18n.s("选择要分享的文件格式，分享到微信、QQ、邮件等", "Pick a format to share via WeChat, QQ, email, etc.")) },
            confirmButton = {
                TextButton(onClick = {
                    showShareDialog = false
                    scope.launch {
                        val uri = shareFile(context, repository, "xlsx")
                        if (uri == null) showStatus(I18n.s("分享失败", "Share failed")) else shareViaIntent(context, uri, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    }
                }) { Text("Excel (.xlsx)") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showShareDialog = false
                        scope.launch {
                            val uri = shareFile(context, repository, "json")
                            if (uri == null) showStatus(I18n.s("分享失败", "Share failed")) else shareViaIntent(context, uri, "application/json")
                        }
                    }) { Text(I18n.s("JSON 备份", "JSON backup")) }
                    TextButton(onClick = { showShareDialog = false }) { Text(I18n.s("取消", "Cancel")) }
                }
            },
        )
    }

    // 新建账户弹窗
    if (newAccountDialog) {
        AccountNameDialog(
            title = I18n.s("新建账户", "New account"),
            onConfirm = { name ->
                newAccountDialog = false
                scope.launch {
                    accounts.add(name)
                    showStatus(I18n.s("已创建账户「$name」并切换", "Created and switched to \"$name\""))
                }
            },
            onDismiss = { newAccountDialog = false },
        )
    }

    // 重命名账户弹窗
    editingProfile?.let { p ->
        AccountNameDialog(
            title = I18n.s("重命名账户", "Rename account"),
            initial = p.name,
            onConfirm = { name ->
                editingProfile = null
                scope.launch { accounts.rename(p.id, name) }
            },
            onDismiss = { editingProfile = null },
        )
    }

    // 删除账户确认弹窗
    deletingProfile?.let { p ->
        AccountDeleteDialog(
            name = p.name,
            onConfirm = {
                deletingProfile = null
                if (profiles.size <= 1) {
                    showStatus(I18n.s("至少需要保留一个账户", "At least one account is required"))
                } else {
                    scope.launch {
                        accounts.deleteProfile(p.id)
                        showStatus(I18n.s("已删除账户「${p.name}」", "Deleted account \"${p.name}\""))
                    }
                }
            },
            onDismiss = { deletingProfile = null },
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column {
        Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { content() }
    }
}

@Composable
private fun SettingsItem(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(4.dp),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            icon()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private data class ImportBundle(
    val deposits: List<Deposit>,
    val skipped: Int,
    val source: String,
    /** 历史资产快照（仅 JSON 备份携带） */
    val snapshots: List<AssetSnapshot> = emptyList(),
)

private fun timestampName(ext: String): String =
    "deposit_book_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "." + ext

/** 写入 Download 目录（Android 10+ 用 MediaStore，低版本用应用专属目录） */
private fun saveToDownloads(
    context: Context,
    name: String,
    mime: String,
    bytes: ByteArray,
): String? {
    return try {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: return null
            "Download/$name"
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
            val file = java.io.File(dir, name)
            file.writeBytes(bytes)
            file.absolutePath
        }
    } catch (e: Exception) {
        null
    }
}

private suspend fun exportJson(context: Context, repository: DepositRepository): String? =
    withContext(Dispatchers.IO) {
        try {
            // v2 多账户备份：accounts[] 每账户一包存款；顶层 deposits 镜像全部数据（旧版 App 仍可读）
            val allDeposits = repository.getAllDepositsAllAccounts()
            val profiles = repository.accounts.profiles.value
            fun toDto(d: Deposit) = DepositDto(
                accountName = d.accountName,
                owner = d.owner,
                productName = d.productName,
                principal = d.principal,
                annualRate = d.annualRate,
                startDate = d.startDate,
                endDate = d.endDate,
                termDays = d.termDays,
                note = d.note,
                isActive = d.isActive,
                createdAt = d.createdAt,
                updatedAt = d.updatedAt,
            )
            val backup = BackupFile(
                appVersion = BuildConfig.VERSION_NAME,
                accounts = profiles.map { p ->
                    AccountDto(
                        name = p.name,
                        sortOrder = p.sortOrder,
                        deposits = allDeposits.filter { it.profileId == p.id }.map { toDto(it) },
                    )
                },
                deposits = allDeposits.map { toDto(it) },
                snapshots = repository.getAllSnapshotsOnce().map { s ->
                    SnapshotDto(
                        profileName = profiles.firstOrNull { it.id == s.profileId }?.name ?: "",
                        day = s.day,
                        totalPrincipal = s.totalPrincipal,
                        totalInterest = s.totalInterest,
                        totalValue = s.totalValue,
                        activeCount = s.activeCount,
                        recordedAt = s.recordedAt,
                        manual = s.manual,
                    )
                },
            )
            saveToDownloads(
                context,
                timestampName("json"),
                "application/json",
                BackupCodec.encodeBackup(backup).toByteArray(Charsets.UTF_8),
            )
        } catch (e: Exception) {
            null
        }
    }

private suspend fun exportXlsx(context: Context, repository: DepositRepository): String? =
    withContext(Dispatchers.IO) {
        try {
            // 每个账户一个 sheet（sheet 名 = 账户昵称）
            val profiles = repository.accounts.profiles.value
            val all = repository.getAllDepositsAllAccounts()
            val sheets = profiles.map { p -> p.name to all.filter { it.profileId == p.id } }
            val bytes = XlsxExporter.exportSheets(sheets)
            saveToDownloads(
                context,
                timestampName("xlsx"),
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                bytes,
            )
        } catch (e: Exception) {
            null
        }
    }

/** 存期天数 → 展示文本（1 年 / 6 月 / 30 天） */
private fun termDisplay(days: Long?): String? = when {
    days == null -> null
    days > 0 && days % 365L == 0L -> I18n.s("${days / 365} 年", "${days / 365} year(s)")
    days % 30L == 0L -> I18n.s("${days / 30} 月", "${days / 30} month(s)")
    else -> I18n.s("$days 天", "$days day(s)")
}

/**
 * 产品名称维护：新增/编辑时填写名称、默认存期（年/月/天）与「允许修改存期」。
 * - 系统预置（1/2/3/5 年期整存整取）存期固定，不显示编辑按钮，仅可删除
 * - 自定义产品可编辑全部字段
 */
@Composable
private fun ProductOptionsSection(
    defs: List<ProductDef>,
    onAdd: (ProductDef) -> Unit,
    onUpdate: (ProductDef) -> Unit,
    onRemove: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onReset: () -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }
    var editingDef by remember { mutableStateOf<ProductDef?>(null) }

    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                I18n.s("产品名称", "Products"),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onReset) {
                Text(I18n.s("恢复默认", "Reset"), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(6.dp))

        defs.forEach { def ->
            val isPreset = OptionsStore.DEFAULT_PRODUCT_DEFS.any { it.name == def.name }
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(def.name, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    // 系统预置存期固定，不提供编辑按钮；自定义产品可编辑
                    if (!isPreset) {
                        IconButton(
                            onClick = { editingDef = def },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Edit,
                                contentDescription = I18n.s("编辑 ${def.name}", "Edit ${def.name}"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = { onRemove(def.name) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = I18n.s("删除 ${def.name}", "Delete ${def.name}"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                val termText = termDisplay(def.termDays)
                Text(
                    when {
                        termText == null ->
                            if (def.allowModify) I18n.s("无默认存期；选择后由用户填写", "No default term; user enters it")
                            else I18n.s("无默认存期；选择后由用户填写（不锁定）", "No default term; user enters it (not locked)")
                        def.allowModify -> I18n.s("默认存期 $termText · 选择后可修改存期", "Default term $termText · modifiable")
                        else -> I18n.s("存期 $termText · 固定不可修改", "Term $termText · fixed")
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showAdd = true }) { Text(I18n.s("添加产品", "Add product")) }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showAdd) {
        ProductDefDialog(
            title = I18n.s("添加产品", "Add product"),
            initial = null,
            onDismiss = { showAdd = false },
            onConfirm = { def ->
                onAdd(def)
                showAdd = false
            },
        )
    }

    editingDef?.let { def ->
        ProductDefDialog(
            title = I18n.s("编辑产品", "Edit product"),
            initial = def,
            onDismiss = { editingDef = null },
            onConfirm = { newDef ->
                if (newDef.name != def.name && defs.none { it.name == newDef.name }) {
                    onRename(def.name, newDef.name)
                }
                onUpdate(newDef)
                editingDef = null
            },
        )
    }
}

/**
 * 产品定义对话框：名称 + 默认存期（数值 + 单位 年/月/天）+ 是否允许修改存期。
 * 存期数值留空 = 无默认存期（选择后由用户填写）。
 */
@Composable
private fun ProductDefDialog(
    title: String,
    initial: ProductDef?,
    onDismiss: () -> Unit,
    onConfirm: (ProductDef) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    val days0 = initial?.termDays
    var count by remember {
        mutableStateOf(
            when {
                days0 == null -> ""
                days0 > 0 && days0 % 365L == 0L -> (days0 / 365L).toString()
                days0 % 30L == 0L -> (days0 / 30L).toString()
                else -> days0.toString()
            },
        )
    }
    var unit by remember {
        mutableStateOf(
            when {
                days0 == null -> "Y"
                days0 > 0 && days0 % 365L == 0L -> "Y"
                days0 % 30L == 0L -> "M"
                else -> "D"
            },
        )
    }
    var allowModify by remember { mutableStateOf(initial?.allowModify ?: true) }

    val countVal = count.trim().toLongOrNull()
    val days = when (unit) {
        "Y" -> countVal?.times(365L)
        "M" -> countVal?.times(30L)
        else -> countVal
    }
    val valid = name.isNotBlank() && (countVal == null || countVal > 0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(I18n.s("产品名称", "Product name"), fontSize = 12.sp) },
                    placeholder = { Text(I18n.s("如：三年大额存单", "e.g. 3-year CD"), fontSize = 12.sp) },
                    singleLine = true,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = count,
                        onValueChange = { count = it.filter { c -> c.isDigit() } },
                        label = { Text(I18n.s("默认存期", "Default term"), fontSize = 12.sp) },
                        placeholder = { Text(I18n.s("留空＝选择后自填", "Blank = user enters"), fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Y", "M", "D").forEach { c ->
                            androidx.compose.material3.FilterChip(
                                selected = unit == c,
                                onClick = { unit = c },
                                label = {
                                    Text(
                                        when (c) {
                                            "Y" -> I18n.s("年", "Y")
                                            "M" -> I18n.s("月", "M")
                                            else -> I18n.s("天", "D")
                                        },
                                        fontSize = 12.sp,
                                    )
                                },
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(I18n.s("允许修改存期", "Allow changing the term"), fontSize = 13.sp)
                        Text(
                            I18n.s("关闭后，选择该产品时存期将固定锁死，不可修改", "When off, the term is locked once the product is selected"),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = allowModify,
                        onCheckedChange = { allowModify = it },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(ProductDef(name.trim(), days, allowModify)) },
            ) { Text(I18n.s("确定", "OK")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(I18n.s("取消", "Cancel")) }
        },
    )
}

@Composable
private fun OptionsSection(
    title: String,
    items: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRename: (String, String) -> Unit,
    placeholder: String,
) {
    var input by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }
    var editInput by remember { mutableStateOf("") }

    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))

        items.forEach { item ->
            if (editing == item) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = editInput,
                        onValueChange = { editInput = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = {
                        if (editInput.isNotBlank()) {
                            onRename(item, editInput)
                            editing = null
                        }
                    }, enabled = editInput.isNotBlank()) { Text(I18n.s("保存", "Save")) }
                    TextButton(onClick = { editing = null }) { Text(I18n.s("取消", "Cancel")) }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(item, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = { editing = item; editInput = item },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = I18n.s("编辑 $item", "Edit $item"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = { onRemove(item) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = I18n.s("删除 $item", "Delete $item"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(placeholder, fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = {
                    if (input.isNotBlank()) {
                        onAdd(input)
                        input = ""
                    }
                },
                enabled = input.isNotBlank(),
            ) { Text(I18n.s("添加", "Add")) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private suspend fun shareFile(context: Context, repository: DepositRepository, type: String): Uri? = withContext(Dispatchers.IO) {
    try {
        val dir = File(context.cacheDir, "share")
        dir.mkdirs()
        val name = timestampName(if (type == "xlsx") "xlsx" else "json")
        val file = File(dir, name)
        if (type == "xlsx") {
            // 每个账户一个 sheet
            val profiles = repository.accounts.profiles.value
            val all = repository.getAllDepositsAllAccounts()
            file.writeBytes(XlsxExporter.exportSheets(profiles.map { p -> p.name to all.filter { it.profileId == p.id } }))
        } else {
            // v2 多账户备份
            val all = repository.getAllDepositsAllAccounts()
            val profiles = repository.accounts.profiles.value
            val backup = BackupFile(
                appVersion = BuildConfig.VERSION_NAME,
                accounts = profiles.map { p ->
                    AccountDto(
                        name = p.name,
                        sortOrder = p.sortOrder,
                        deposits = all.filter { it.profileId == p.id }.map { d ->
                            DepositDto(
                                accountName = d.accountName,
                                owner = d.owner,
                                productName = d.productName,
                                principal = d.principal,
                                annualRate = d.annualRate,
                                startDate = d.startDate,
                                endDate = d.endDate,
                                termDays = d.termDays,
                                note = d.note,
                                isActive = d.isActive,
                                createdAt = d.createdAt,
                                updatedAt = d.updatedAt,
                            )
                        },
                    )
                },
                deposits = all.map { d ->
                    DepositDto(
                        accountName = d.accountName,
                        owner = d.owner,
                        productName = d.productName,
                        principal = d.principal,
                        annualRate = d.annualRate,
                        startDate = d.startDate,
                        endDate = d.endDate,
                        termDays = d.termDays,
                        note = d.note,
                        isActive = d.isActive,
                        createdAt = d.createdAt,
                        updatedAt = d.updatedAt,
                    )
                },
                snapshots = repository.getAllSnapshotsOnce().map { s ->
                    SnapshotDto(
                        profileName = profiles.firstOrNull { it.id == s.profileId }?.name ?: "",
                        day = s.day,
                        totalPrincipal = s.totalPrincipal,
                        totalInterest = s.totalInterest,
                        totalValue = s.totalValue,
                        activeCount = s.activeCount,
                        recordedAt = s.recordedAt,
                        manual = s.manual,
                    )
                },
            )
            file.writeText(BackupCodec.encodeBackup(backup), Charsets.UTF_8)
        }
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    } catch (e: Exception) {
        null
    }
}

private fun shareViaIntent(context: Context, uri: Uri, mimeType: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    // 分享面板短暂离开应用，挂起锁避免返回时要求重新验证
    LockManager.suspend()
    context.startActivity(Intent.createChooser(intent, I18n.s("分享到...", "Share to…")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}


@Composable
private fun SecuritySection() {
    val context = LocalContext.current
    val app = context.applicationContext as com.pxy.depositbook.DepositApp
    val security = app.security
    var enabled by remember { mutableStateOf(security.isEnabled()) }
    var pinConfigured by remember { mutableStateOf(security.hasPin()) }
    var patternConfigured by remember { mutableStateOf(security.hasPattern()) }
    var showSet by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(0) }
    var tempPin by remember { mutableStateOf("") }
    var tempPattern by remember { mutableStateOf("") }
    // 当前设置弹窗针对的类型（single 流程里选择改数字密码还是手势密码）
    var setType by remember { mutableStateOf("pin") }
    // 弹窗流程：single = 只设置一种密码（修改）；enable = 开启保护，密码→手势依次配置
    var flowMode by remember { mutableStateOf("single") }
    var pendingEnable by remember { mutableStateOf(false) }
    var setupHint by remember { mutableStateOf("") }

    SettingsGroup(I18n.s("安全", "Security")) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(I18n.s("应用锁", "App lock"))
                    Text(I18n.s("从后台切回或首次进入需要验证", "Verification required when returning from background or first launch"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            // 规则：disable → enable 必须完整配置一遍（密码两次 + 手势两次）；
                            // 中途取消或两次不一致导致未完成 → 不会开启保护
                            setType = "pin"
                            flowMode = "enable"
                            pendingEnable = true
                            showSet = true
                            step = 0
                            tempPin = ""
                            tempPattern = ""
                            setupHint = I18n.s("开启应用锁：请依次设置数字密码（6位）和手势密码，各输入两次", "Enabling app lock: set a 6-digit PIN and a pattern, each entered twice")
                        } else {
                            enabled = false
                            security.setEnabled(false)
                        }
                    },
                )
            }
            if (enabled) {
                Text(
                    I18n.s("数字密码与手势密码均已配置；下次解锁默认使用最近一次解锁的方式", "Both PIN and pattern are configured; the last method used is remembered for the next unlock"),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    TextButton(onClick = {
                        setType = "pin"
                        flowMode = "single"
                        showSet = true
                        step = 0
                        tempPin = ""
                        tempPattern = ""
                    }) {
                        Text(I18n.s("修改数字密码", "Change PIN"))
                    }
                    TextButton(onClick = {
                        setType = "pattern"
                        flowMode = "single"
                        showSet = true
                        step = 0
                        tempPin = ""
                        tempPattern = ""
                    }) {
                        Text(I18n.s("修改手势密码", "Change Pattern"))
                    }
                }
            }
        }
    }

    if (showSet) {
        androidx.compose.ui.window.Dialog(onDismissRequest = {
            showSet = false
            pendingEnable = false
            flowMode = "single"
        }) {
            androidx.compose.material3.Surface(shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(8.dp)) {
                    if (setupHint.isNotBlank()) {
                        Text(
                            setupHint,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    if (flowMode == "enable") {
                        // 开启保护流程：数字密码（设+确认）→ 手势密码（设+确认）
                        // 步骤：0 设密码 / 1 确认密码 / 2 设手势 / 3 确认手势
                        // 两次不匹配时 onError 回到该段第 0 步，重新输入两次
                        when (step) {
                            0 -> PinLock(
                                title = I18n.s("第 1/4 步：设置数字密码（6位）", "Step 1/4: Set PIN (6 digits)"),
                                onSuccess = { pin -> tempPin = pin; step = 1 },
                            )
                            1 -> PinLock(
                                title = I18n.s("第 2/4 步：确认数字密码", "Step 2/4: Confirm PIN"),
                                onVerify = { it == tempPin },
                                onSuccess = {
                                    security.setPin(tempPin)
                                    pinConfigured = true
                                    step = 2
                                },
                                onError = { step = 0 }, // 两次不一致 → 重新输入两次
                            )
                            2 -> PatternLock(
                                title = I18n.s("第 3/4 步：设置手势密码（至少4点）", "Step 3/4: Set pattern (at least 4 dots)"),
                                onSuccess = { pattern -> tempPattern = pattern; step = 3 },
                            )
                            else -> PatternLock(
                                title = I18n.s("第 4/4 步：确认手势密码", "Step 4/4: Confirm pattern"),
                                onVerify = { it == tempPattern },
                                onSuccess = {
                                    security.setPattern(tempPattern)
                                    patternConfigured = true
                                    security.setEnabled(true)
                                    enabled = true
                                    security.setLockType("pin")
                                    showSet = false
                                    pendingEnable = false
                                    flowMode = "single"
                                    setupHint = ""
                                },
                                onError = { step = 2 }, // 两次不一致 → 重新绘制两次
                            )
                        }
                    } else if (setType == "pin") {
                        if (step == 0) {
                            PinLock(title = I18n.s("设置数字密码（6位）", "Set PIN (6 digits)"), onSuccess = { pin -> tempPin = pin; step = 1 })
                        } else {
                            PinLock(
                                title = I18n.s("确认数字密码", "Confirm PIN"),
                                onVerify = { it == tempPin },
                                onSuccess = {
                                    security.setPin(tempPin)
                                    pinConfigured = true
                                    showSet = false
                                    setupHint = ""
                                },
                                onError = { step = 0 }, // 两次不一致 → 重新输入两次
                            )
                        }
                    } else {
                        if (step == 0) {
                            PatternLock(title = I18n.s("设置手势密码（至少4点）", "Set pattern (at least 4 dots)"), onSuccess = { pattern -> tempPattern = pattern; step = 1 })
                        } else {
                            PatternLock(
                                title = I18n.s("确认手势密码", "Confirm pattern"),
                                onVerify = { it == tempPattern },
                                onSuccess = {
                                    security.setPattern(tempPattern)
                                    patternConfigured = true
                                    showSet = false
                                    setupHint = ""
                                },
                                onError = { step = 0 }, // 两次不一致 → 重新绘制两次
                            )
                        }
                    }
                }
            }
        }
    }
}
