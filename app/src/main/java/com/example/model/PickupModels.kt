package com.example.model

import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class SituationCategory(
    val id: String,
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
    val promptContext: String,
) {
    CAFE(
        id = "CAFE",
        labelRes = R.string.cat_cafe,
        icon = Icons.Rounded.LocalCafe,
        promptContext = "В кофейне, столовой или уютном кафе во время обеденного перерыва",
    ),
    TRANSIT(
        id = "TRANSIT",
        labelRes = R.string.cat_transit,
        icon = Icons.Rounded.DirectionsBus,
        promptContext = "На остановке, в метро или по пути на работу и домой",
    ),
    WORK_BREAK(
        id = "WORK_BREAK",
        labelRes = R.string.cat_work_break,
        icon = Icons.Rounded.WorkOutline,
        promptContext = "Во время перерыва рядом с работой или в бизнес-центре",
    ),
    CITY_WALK(
        id = "CITY_WALK",
        labelRes = R.string.cat_city_walk,
        icon = Icons.Rounded.Park,
        promptContext = "На прогулке в парке, на набережной или в центре города в выходной",
    ),
    MARKET(
        id = "MARKET",
        labelRes = R.string.cat_market,
        icon = Icons.Rounded.ShoppingBag,
        promptContext = "В продуктовом магазине, на фермерском рынке или в торговом центре",
    ),
    EVENING(
        id = "EVENING",
        labelRes = R.string.cat_evening,
        icon = Icons.Rounded.Nightlife,
        promptContext = "На вечерней прогулке, ярмарке или городском мероприятии",
    ),
    CUSTOM(
        id = "CUSTOM",
        labelRes = R.string.cat_custom,
        icon = Icons.Rounded.AutoAwesome,
        promptContext = "Повседневная городская встреча и дружеское знакомство",
    );

    companion object {
        fun fromId(raw: String?): SituationCategory =
            entries.firstOrNull { it.id == raw } ?: CUSTOM
    }
}

enum class LineTone(
    val id: String,
    @param:StringRes val labelRes: Int,
    val promptGuidance: String,
) {
    WARM(
        id = "WARM",
        labelRes = R.string.tone_warm,
        promptGuidance = "Тёплый, дружелюбный, искренний и располагающий к разговору",
    ),
    PLAYFUL(
        id = "PLAYFUL",
        labelRes = R.string.tone_playful,
        promptGuidance = "Лёгкий, с мягкой улыбкой и добрым юмором, без пошлости",
    ),
    WITTY(
        id = "WITTY",
        labelRes = R.string.tone_witty,
        promptGuidance = "Остроумный, находчивый и запоминающийся",
    ),
    COMPLIMENT(
        id = "COMPLIMENT",
        labelRes = R.string.tone_compliment,
        promptGuidance = "Искренний, уважительный комплимент и открытый вопрос для продолжения беседы",
    );

    companion object {
        fun fromId(raw: String?): LineTone =
            entries.firstOrNull { it.id == raw } ?: WARM
    }
}

data class GeneratedLine(
    val localId: String,
    val text: String,
    val contextTip: String,
    val category: SituationCategory,
    val tone: LineTone,
)

@Keep
@IgnoreExtraProperties
data class FavoriteLine(
    @DocumentId val id: String = "",
    val userId: String = "",
    val text: String = "",
    val category: String = SituationCategory.CUSTOM.id,
    val tone: String = LineTone.WARM.id,
    val contextTip: String = "",
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun categoryEnum(): SituationCategory = SituationCategory.fromId(category)
    fun toneEnum(): LineTone = LineTone.fromId(tone)
}
