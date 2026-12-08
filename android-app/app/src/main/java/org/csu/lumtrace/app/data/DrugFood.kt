package org.csu.lumtrace.app.data

/**
 * 用药饮食禁忌：在线走 /drug-food/query，离线用内置知识库，内容与后端 drug_food_rule 种子数据一致。
 */
data class DrugFoodDto(
    val drugName: String = "",
    val forbidFood: String? = null,
    val suggestFood: String? = null,
    val tip: String? = null,
    val source: String? = null,
    val disclaimer: String? = null
)

data class DrugFoodEntry(
    val drug: String,
    val forbid: String,
    val suggest: String,
    val tip: String
)

object LocalDrugFood {

    val list = listOf(
        DrugFoodEntry("头孢克肟", "酒精及含酒精饮料、酒心巧克力", "清淡饮食、多饮水", "头孢类药物与酒精可导致双硫仑样反应，严重可危及生命"),
        DrugFoodEntry("头孢拉定", "酒精及含酒精食品", "清淡饮食、维生素丰富蔬果", "服药期间及停药后7天内严禁饮酒"),
        DrugFoodEntry("阿莫西林", "酸性食物(柑橘、醋)", "温和易消化食物", "酸性环境可能降低药效"),
        DrugFoodEntry("甲硝唑", "酒精类饮品", "清淡饮食", "与酒精同服可引起严重不良反应"),
        DrugFoodEntry("布洛芬", "空腹、辛辣食物、咖啡", "饭后温水送服", "空腹服用可能刺激胃黏膜"),
        DrugFoodEntry("阿司匹林", "酸性食物、酒", "饭后服用", "空腹或饮酒增加胃出血风险"),
        DrugFoodEntry("对乙酰氨基酚", "酒精", "正常饮食", "与酒精同服增加肝损伤风险"),
        DrugFoodEntry("奥美拉唑", "油腻食物", "清淡、易消化", "饭前30分钟服用效果最佳"),
        DrugFoodEntry("蒙脱石散", "其他药物(需间隔)", "温水冲服", "需与其他药物间隔1-2小时服用"),
        DrugFoodEntry("氯雷他定", "葡萄柚汁", "正常饮食", "葡萄柚汁可能影响药物代谢"),
        DrugFoodEntry("阿奇霉素", "乳制品(牛奶)", "饭后或空腹均可", "乳制品可能影响吸收"),
        DrugFoodEntry("左氧氟沙星", "乳制品、含铁食物", "多饮水", "与钙铁同服降低药物吸收"),
        DrugFoodEntry("氨氯地平", "西柚/葡萄柚", "低盐饮食", "西柚影响降压药代谢，可能导致低血压"),
        DrugFoodEntry("卡托普利", "高钾食物(香蕉、橙子)", "低盐饮食", "可能引起血钾升高"),
        DrugFoodEntry("二甲双胍", "酒精、高糖食物", "控制碳水化合物摄入", "饮酒增加乳酸酸中毒风险"),
        DrugFoodEntry("格列本脲", "高糖食物", "定时定量进餐", "不按时进餐可能引起低血糖"),
        DrugFoodEntry("硝酸甘油", "酒精、西柚", "低脂饮食", "与酒精同服可能导致严重低血压"),
        DrugFoodEntry("华法林", "维生素K丰富食物(菠菜、甘蓝)", "饮食均衡稳定", "大量摄入维生素K可降低抗凝效果"),
        DrugFoodEntry("地高辛", "高纤维食物、乳制品", "含钾丰富食物", "需监测血钾，避免低钾"),
        DrugFoodEntry("泼尼松", "高盐高糖食物", "高蛋白、高钙、低盐", "长期服用注意补钙"),
        DrugFoodEntry("阿托伐他汀", "西柚/葡萄柚", "低脂饮食", "西柚可增加药物浓度导致肌病风险"),
        DrugFoodEntry("氯吡格雷", "酒精", "清淡饮食", "饮酒可能增加出血风险"),
        DrugFoodEntry("叶酸", "浓茶、咖啡", "富含铁质食物", "茶和咖啡影响叶酸吸收"),
        DrugFoodEntry("碳酸钙", "高草酸食物(菠菜)", "含维生素D食物", "草酸影响钙吸收，随餐服用效果好")
    )

    val hotNames = listOf("头孢克肟", "阿莫西林", "布洛芬", "二甲双胍", "华法林", "阿托伐他汀")

    fun query(keyword: String): DrugFoodEntry? {
        val q = keyword.trim()
        if (q.isEmpty()) return null
        return list.firstOrNull { it.drug == q }
            ?: list.firstOrNull { it.drug.contains(q) || q.contains(it.drug) }
    }

    fun toDto(entry: DrugFoodEntry) = DrugFoodDto(
        drugName = entry.drug,
        forbidFood = entry.forbid,
        suggestFood = entry.suggest,
        tip = entry.tip,
        source = "LOCAL",
        disclaimer = "内容来自内置知识库，仅供参考"
    )

    fun notFound(query: String) = DrugFoodDto(
        drugName = query,
        tip = "暂未收录该药品的饮食禁忌，建议咨询药师或查看药品说明书。",
        source = "LOCAL",
        disclaimer = "内容来自内置知识库，仅供参考"
    )
}
