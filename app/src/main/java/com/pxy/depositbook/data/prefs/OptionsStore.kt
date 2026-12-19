package com.pxy.depositbook.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson

/**
 * 银行名称、产品名称等可维护的下拉选项，保存在本地 SharedPreferences。
 */

/** 产品定义：默认存期（天）+ 是否允许用户在存款里修改存期 */
data class ProductDef(
    val name: String,
    /** 默认存期天数；null 表示由用户自行填写 */
    val termDays: Long?,
    /** true = 选择该产品后存期可修改；false = 锁定 */
    val allowModify: Boolean,
    /** true = 活期类产品：按天计息、永不到期（不计存期） */
    val perpetual: Boolean = false,
)

class OptionsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("deposit_options", Context.MODE_PRIVATE)

    init {
        migrateIfNeeded()
    }

    /**
     * 早期版本把一批默认银行/产品预置写进了本地缓存。
     * 默认值调整后，需要移除这些「旧预置项」，但保留用户自己添加的项。
     */
    private fun migrateIfNeeded() {
        if (prefs.getInt(KEY_VERSION, 0) >= CURRENT_VERSION) return
        val from = prefs.getInt(KEY_VERSION, 0)

        val legacyBanks = setOf(
            "中关村银行", "辽宁振兴银行", "新韩银行", "新城银行", "三星人寿",
            "众邦银行", "辽沈银行", "微信", "支付宝", "其他",
        )
        val legacyProducts = setOf(
            "一年定期", "三年定期", "五年定期", "活期", "月有余", "大额存单", "其他",
        )

        if (from < 2) {
            stripLegacy(KEY_BANKS, legacyBanks)
            stripLegacy(KEY_PRODUCTS, legacyProducts)
        }
        if (from < 3) {
            // 迁移产品：旧字符串列表 → 带默认存期的定义；老默认名换成对应整存整取
            val old = read(KEY_PRODUCTS, emptyList())
            val defs = old.filter { it.isNotBlank() && it !in legacyProducts }
                .map { ProductDef(it, guessLegacyTerm(it), allowModify = true) }
                .toMutableList()
            DEFAULT_PRODUCT_DEFS.forEach { p ->
                if (defs.none { it.name == p.name }) defs.add(p)
            }
            prefs.edit().putString(KEY_PRODUCT_DEFS, gson.toJson(defs)).apply()
            prefs.edit().remove(KEY_PRODUCTS).apply()
        }

        if (from < 4) {
            // 新增「活期」预置产品：默认 10 年（3650 天）、存期可修改；老用户已自定义则保留
            val raw = prefs.getString(KEY_PRODUCT_DEFS, null)
            if (raw != null) {
                val defs = runCatching { gson.fromJson(raw, Array<ProductDef>::class.java).toList().toMutableList() }
                    .getOrDefault(DEFAULT_PRODUCT_DEFS.toMutableList())
                if (defs.none { it.name == "活期" }) {
                    defs.add(ProductDef("活期", 3650L, true))
                    prefs.edit().putString(KEY_PRODUCT_DEFS, gson.toJson(defs)).apply()
                }
            }
        }

        if (from < 5) {
            // 活期改为按天计息、永不到期：修正老用户缓存的「活期」定义（10 年 → 永不到期）
            val raw = prefs.getString(KEY_PRODUCT_DEFS, null)
            if (raw != null) {
                val defs = runCatching { gson.fromJson(raw, Array<ProductDef>::class.java).toList().toMutableList() }
                    .getOrDefault(DEFAULT_PRODUCT_DEFS.toMutableList())
                var changed = false
                for (i in defs.indices) {
                    if (defs[i].name.contains("活期") && !(defs[i].perpetual && defs[i].termDays == null && !defs[i].allowModify)) {
                        defs[i] = defs[i].copy(termDays = null, allowModify = false, perpetual = true)
                        changed = true
                    }
                }
                if (defs.none { it.name.contains("活期") }) {
                    defs.add(ProductDef("活期", null, false, true))
                    changed = true
                }
                if (changed) prefs.edit().putString(KEY_PRODUCT_DEFS, gson.toJson(defs)).apply()
            }
        }

        prefs.edit().putInt(KEY_VERSION, CURRENT_VERSION).apply()
    }

    /** 旧产品名里猜测默认存期（五年定期 → 1825 天等） */
    private fun guessLegacyTerm(name: String): Long? = when {
        name.contains("五年") || name.contains("5年") -> 365L * 5
        name.contains("三年") || name.contains("3年") -> 365L * 3
        name.contains("两年") || name.contains("二年") || name.contains("2年") -> 365L * 2
        name.contains("一年") || name.contains("1年") -> 365L
        else -> null
    }

    private fun stripLegacy(key: String, legacy: Set<String>) {
        val raw = prefs.getString(key, null) ?: return
        val kept = raw.split("\n")
            .filter { it.isNotBlank() && it !in legacy }
        val editor = prefs.edit()
        if (kept.isEmpty()) editor.remove(key) else editor.putString(key, kept.joinToString("\n"))
        editor.apply()
    }

    /** 银行名称列表（不含姓名） */
    /** 隐私模式默认状态：总览页金额是否默认隐藏（默认关闭） */
    fun privacyDefault(): Boolean = prefs.getBoolean("privacy_default", false)

    /** 当前使用的账户 id（多账户切换记住） */
    fun currentProfileId(): Long {
        val id = prefs.getLong("current_profile_id", 1L)
        return if (id > 0) id else 1L
    }

    fun setCurrentProfileId(id: Long) {
        prefs.edit().putLong("current_profile_id", id).apply()
    }

    /** 到期提醒提前天数（默认 30 天，可在设置里修改，1..365） */
    fun reminderDays(): Int = prefs.getInt("reminder_days", 30).coerceIn(1, 365)

    fun setReminderDays(days: Int) {
        val v = days.coerceIn(1, 365)
        prefs.edit().putInt("reminder_days", v).apply()
        // 同步进程级配置，首页/卡片/明细立即按新天数生效
        com.pxy.depositbook.util.RemindConfig.days = v
    }

    fun setPrivacyDefault(on: Boolean) {
        prefs.edit().putBoolean("privacy_default", on).apply()
    }

    /** 显示语言：zh / en（默认中文） */
    fun language(): String = prefs.getString("language", "zh") ?: "zh"

    fun setLanguage(tag: String) {
        prefs.edit().putString("language", tag).apply()
    }

    /** Android 13+ 通知权限是否已询问过（安装后只问一次，避免每次启动反复弹窗） */
    fun notifPermAsked(): Boolean = prefs.getBoolean("notif_perm_asked", false)

    fun setNotifPermAsked() {
        prefs.edit().putBoolean("notif_perm_asked", true).apply()
    }

    fun banks(): List<String> = read(KEY_BANKS, DEFAULT_BANKS)

    fun addBank(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        // 用户手动重新添加 → 解除「已删除」排除
        val removed = read(KEY_REMOVED_BANKS, emptyList()).filterNot { it.equals(trimmed, ignoreCase = true) }
        prefs.edit().putString(KEY_REMOVED_BANKS, removed.joinToString("\n")).apply()
        add(KEY_BANKS, DEFAULT_BANKS, name)
    }

    fun removeBank(name: String) {
        remove(KEY_BANKS, DEFAULT_BANKS, name)
        // 记住用户主动删除的银行：恢复默认 / 从存款导入时不再出现
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val removed = read(KEY_REMOVED_BANKS, emptyList())
        if (removed.none { it.equals(trimmed, ignoreCase = true) }) {
            prefs.edit().putString(KEY_REMOVED_BANKS, (removed + trimmed).joinToString("\n")).apply()
        }
    }

    /** 用户主动删除过的银行（黑名单）：从已有存款导入时跳过 */
    fun removedBanks(): List<String> = read(KEY_REMOVED_BANKS, emptyList())

    fun renameBank(oldName: String, newName: String) {
        rename(KEY_BANKS, DEFAULT_BANKS, oldName, newName)
        // 若新名字是「已删除黑名单」里的名字，视为用户主动用回，解除排除
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            val removed = read(KEY_REMOVED_BANKS, emptyList()).filterNot { it.equals(trimmed, ignoreCase = true) }
            prefs.edit().putString(KEY_REMOVED_BANKS, removed.joinToString("\n")).apply()
        }
    }

    /** 产品定义（含默认存期与是否允许修改） */
    fun productDefs(): List<ProductDef> {
        val raw = prefs.getString(KEY_PRODUCT_DEFS, null) ?: return DEFAULT_PRODUCT_DEFS
        return runCatching {
            gson.fromJson(raw, Array<ProductDef>::class.java).toList()
        }.getOrDefault(DEFAULT_PRODUCT_DEFS)
    }

    fun setProductDefs(list: List<ProductDef>) {
        prefs.edit().putString(KEY_PRODUCT_DEFS, gson.toJson(list)).apply()
    }

    /** 添加/覆盖产品定义（同名覆盖） */
    fun addProductDef(def: ProductDef) {
        val list = productDefs().filterNot { it.name == def.name }.toMutableList()
        list.add(def)
        setProductDefs(list)
    }

    /** 产品名称列表（显示用） */
    fun products(): List<String> = productDefs().map { it.name }

    fun addProduct(name: String) = addProductDef(ProductDef(name, null, true))

    fun removeProduct(name: String) {
        setProductDefs(productDefs().filterNot { it.name == name })
    }

    fun renameProduct(oldName: String, newName: String) {
        val defs = productDefs().toMutableList()
        val idx = defs.indexOfFirst { it.name == oldName }
        if (idx >= 0 && defs.none { it.name == newName }) {
            defs[idx] = defs[idx].copy(name = newName)
            setProductDefs(defs)
        }
    }

    /** 恢复成默认选项（银行清空，产品为四个整存整取预置）；用户删除过的银行黑名单保留，之后导入仍跳过 */
    fun resetToDefaults() {
        prefs.edit().remove(KEY_BANKS).apply()
        setProductDefs(DEFAULT_PRODUCT_DEFS)
    }

    private fun read(key: String, defaults: List<String>): List<String> {
        val raw = prefs.getString(key, null) ?: return defaults
        return raw.split("\n").filter { it.isNotBlank() }
    }

    private fun add(key: String, defaults: List<String>, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val list = read(key, defaults).toMutableList()
        if (list.none { it.equals(trimmed, ignoreCase = true) }) {
            list += trimmed
            prefs.edit().putString(key, list.joinToString("\n")).apply()
        }
    }

    private fun remove(key: String, defaults: List<String>, name: String) {
        val list = read(key, defaults).filterNot { it == name }
        prefs.edit().putString(key, list.joinToString("\n")).apply()
    }

    private fun rename(key: String, defaults: List<String>, oldName: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == oldName) return
        val list = read(key, defaults).toMutableList()
        val idx = list.indexOf(oldName)
        if (idx >= 0 && list.none { it.equals(trimmed, ignoreCase = true) && it != oldName }) {
            list[idx] = trimmed
            prefs.edit().putString(key, list.joinToString("\n")).apply()
        }
    }

    companion object {
        private const val KEY_BANKS = "banks"
        private const val KEY_REMOVED_BANKS = "banks_removed"
        private const val KEY_PRODUCTS = "products"
        private const val KEY_VERSION = "options_version"
        private const val KEY_PRODUCT_DEFS = "product_defs"

        /** 默认值变更时递增，触发一次本地迁移 */
        private const val CURRENT_VERSION = 5

        private val gson = Gson()

        /** 银行名称默认留空，由用户在「设置 → 选项维护」里自行添加 */
        val DEFAULT_BANKS = emptyList<String>()

        /**
         * 系统预置存期产品：
         * - 1/2/3/5 年期整存整取（365/730/1095/1825 天），选择后存期固定不可改
         * - 活期：按天计息、永不到期（perpetual=true，无默认存期，不可改存期）
         */
        val DEFAULT_PRODUCT_DEFS = listOf(
            ProductDef("1年期整存整取", 365L, false),
            ProductDef("2年期整存整取", 365L * 2, false),
            ProductDef("3年期整存整取", 365L * 3, false),
            ProductDef("5年期整存整取", 365L * 5, false),
            ProductDef("活期", null, false, true),
        )
    }
}
