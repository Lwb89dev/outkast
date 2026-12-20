package net.primal.android.emoji

import net.primal.android.emoji.model.CustomEmoji

/**
 * The 132 original OUTKAST mascot expressions ported from `outkast.app` (`outkast-faces`).
 *
 * Each entry points to its public URL on `https://outkast.app/emoji/outkast/` for NIP-30 event
 * tags (so any Nostr client can render it), while OUTKAST Android resolves the same URL to the
 * bundled asset in `assets/emoji/outkast/` for instant, offline rendering.
 */
internal object OutkastFacesCatalog {

    const val PACK_IDENTIFIER = "outkast-faces"
    const val PACK_TITLE = "OUTKAST faces"
    const val BASE_URL = "https://outkast.app/emoji/outkast"
    private const val ASSET_BASE_URI = "file:///android_asset/emoji/outkast"

    data class FaceEntry(
        val shortcode: String,
        val code: String,
        val name: String,
        val unicodeEmoji: String,
    ) {
        val fileName: String get() = "$code.png"
        val url: String get() = "$BASE_URL/$fileName"
        val assetUri: String get() = "$ASSET_BASE_URI/$fileName"
    }

    val entries: List<FaceEntry> = listOf(
        FaceEntry("outkast_grinning", "1f600", "grinning face", "😀"),
        FaceEntry("outkast_grinning_big_eyes", "1f603", "grinning face with big eyes", "😃"),
        FaceEntry("outkast_grinning_eyes", "1f604", "grinning face with smiling eyes", "😄"),
        FaceEntry("outkast_beaming_eyes", "1f601", "beaming face with smiling eyes", "😁"),
        FaceEntry("outkast_grinning_squinting", "1f606", "grinning squinting face", "😆"),
        FaceEntry("outkast_grinning_sweat", "1f605", "grinning face with sweat", "😅"),
        FaceEntry("outkast_rolling_on_the_floor_lau", "1f923", "rolling on the floor laughing", "🤣"),
        FaceEntry("outkast_tears_of_joy", "1f602", "face with tears of joy", "😂"),
        FaceEntry("outkast_slightly", "1f642", "slightly smiling face", "🙂"),
        FaceEntry("outkast_upside_down", "1f643", "upside-down face", "🙃"),
        FaceEntry("outkast_melting", "1fae0", "melting face", "🫠"),
        FaceEntry("outkast_cracking", "1faeb", "cracking face", "🫫"),
        FaceEntry("outkast_winking", "1f609", "winking face", "😉"),
        FaceEntry("outkast_eyes", "1f60a", "smiling face with smiling eyes", "😊"),
        FaceEntry("outkast_halo", "1f607", "smiling face with halo", "😇"),
        FaceEntry("outkast_hearts", "1f970", "smiling face with hearts", "🥰"),
        FaceEntry("outkast_heart_eyes", "1f60d", "smiling face with heart-eyes", "😍"),
        FaceEntry("outkast_star_struck", "1f929", "star-struck", "🤩"),
        FaceEntry("outkast_blowing_a_kiss", "1f618", "face blowing a kiss", "😘"),
        FaceEntry("outkast_kissing", "1f617", "kissing face", "😗"),
        FaceEntry("outkast_", "263a-fe0f", "smiling face", "☺️"),
        FaceEntry("outkast_kissing_closed_eyes", "1f61a", "kissing face with closed eyes", "😚"),
        FaceEntry("outkast_kissing_eyes", "1f619", "kissing face with smiling eyes", "😙"),
        FaceEntry("outkast_tear", "1f972", "smiling face with tear", "🥲"),
        FaceEntry("outkast_savoring_food", "1f60b", "face savoring food", "😋"),
        FaceEntry("outkast_tongue", "1f61b", "face with tongue", "😛"),
        FaceEntry("outkast_winking_tongue", "1f61c", "winking face with tongue", "😜"),
        FaceEntry("outkast_zany", "1f92a", "zany face", "🤪"),
        FaceEntry("outkast_squinting_tongue", "1f61d", "squinting face with tongue", "😝"),
        FaceEntry("outkast_money_mouth", "1f911", "money-mouth face", "🤑"),
        FaceEntry("outkast_open_hands", "1f917", "smiling face with open hands", "🤗"),
        FaceEntry("outkast_hover_mouth", "1f92d", "face with hand over mouth", "🤭"),
        FaceEntry("outkast_open_eyes_hover_mouth", "1fae2", "face with open eyes and hand over mouth", "🫢"),
        FaceEntry("outkast_peeking_eye", "1fae3", "face with peeking eye", "🫣"),
        FaceEntry("outkast_shushing", "1f92b", "shushing face", "🤫"),
        FaceEntry("outkast_thinking", "1f914", "thinking face", "🤔"),
        FaceEntry("outkast_saluting", "1fae1", "saluting face", "🫡"),
        FaceEntry("outkast_zipper_mouth", "1f910", "zipper-mouth face", "🤐"),
        FaceEntry("outkast_raised_eyebrow", "1f928", "face with raised eyebrow", "🤨"),
        FaceEntry("outkast_neutral", "1f610", "neutral face", "😐"),
        FaceEntry("outkast_expressionless", "1f611", "expressionless face", "😑"),
        FaceEntry("outkast_without_mouth", "1f636", "face without mouth", "😶"),
        FaceEntry("outkast_dotted_line", "1fae5", "dotted line face", "🫥"),
        FaceEntry("outkast_in_clouds", "1f636-200d-1f32b-fe0f", "face in clouds", "😶\u200D🌫️"),
        FaceEntry("outkast_smirking", "1f60f", "smirking face", "😏"),
        FaceEntry("outkast_unamused", "1f612", "unamused face", "😒"),
        FaceEntry("outkast_rolling_eyes", "1f644", "face with rolling eyes", "🙄"),
        FaceEntry("outkast_grimacing", "1f62c", "grimacing face", "😬"),
        FaceEntry("outkast_exhaling", "1f62e-200d-1f4a8", "face exhaling", "😮\u200D💨"),
        FaceEntry("outkast_lying", "1f925", "lying face", "🤥"),
        FaceEntry("outkast_shaking", "1fae8", "shaking face", "🫨"),
        FaceEntry(
            shortcode = "outkast_head_shaking_horizontall",
            code = "1f642-200d-2194-fe0f",
            name = "head shaking horizontally",
            unicodeEmoji = "🙂\u200D↔️",
        ),
        FaceEntry("outkast_head_shaking_vertically", "1f642-200d-2195-fe0f", "head shaking vertically", "🙂\u200D↕️"),
        FaceEntry("outkast_relieved", "1f60c", "relieved face", "😌"),
        FaceEntry("outkast_pensive", "1f614", "pensive face", "😔"),
        FaceEntry("outkast_sleepy", "1f62a", "sleepy face", "😪"),
        FaceEntry("outkast_drooling", "1f924", "drooling face", "🤤"),
        FaceEntry("outkast_sleeping", "1f634", "sleeping face", "😴"),
        FaceEntry("outkast_bags_under_eyes", "1fae9", "face with bags under eyes", "🫩"),
        FaceEntry("outkast_medical_mask", "1f637", "face with medical mask", "😷"),
        FaceEntry("outkast_thermometer", "1f912", "face with thermometer", "🤒"),
        FaceEntry("outkast_head_bandage", "1f915", "face with head-bandage", "🤕"),
        FaceEntry("outkast_nauseated", "1f922", "nauseated face", "🤢"),
        FaceEntry("outkast_vomiting", "1f92e", "face vomiting", "🤮"),
        FaceEntry("outkast_sneezing", "1f927", "sneezing face", "🤧"),
        FaceEntry("outkast_hot", "1f975", "hot face", "🥵"),
        FaceEntry("outkast_cold", "1f976", "cold face", "🥶"),
        FaceEntry("outkast_woozy", "1f974", "woozy face", "🥴"),
        FaceEntry("outkast_crossed_out_eyes", "1f635", "face with crossed-out eyes", "😵"),
        FaceEntry("outkast_spiral_eyes", "1f635-200d-1f4ab", "face with spiral eyes", "😵\u200D💫"),
        FaceEntry("outkast_exploding_head", "1f92f", "exploding head", "🤯"),
        FaceEntry("outkast_cowboy_hat", "1f920", "cowboy hat face", "🤠"),
        FaceEntry("outkast_partying", "1f973", "partying face", "🥳"),
        FaceEntry("outkast_disguised", "1f978", "disguised face", "🥸"),
        FaceEntry("outkast_sunglasses", "1f60e", "smiling face with sunglasses", "😎"),
        FaceEntry("outkast_nerd", "1f913", "nerd face", "🤓"),
        FaceEntry("outkast_monocle", "1f9d0", "face with monocle", "🧐"),
        FaceEntry("outkast_confused", "1f615", "confused face", "😕"),
        FaceEntry("outkast_diagonal_mouth", "1fae4", "face with diagonal mouth", "🫤"),
        FaceEntry("outkast_worried", "1f61f", "worried face", "😟"),
        FaceEntry("outkast_slightly_frowning", "1f641", "slightly frowning face", "🙁"),
        FaceEntry("outkast_frowning", "2639-fe0f", "frowning face", "☹️"),
        FaceEntry("outkast_open_mouth", "1f62e", "face with open mouth", "😮"),
        FaceEntry("outkast_hushed", "1f62f", "hushed face", "😯"),
        FaceEntry("outkast_astonished", "1f632", "astonished face", "😲"),
        FaceEntry("outkast_flushed", "1f633", "flushed face", "😳"),
        FaceEntry("outkast_distorted", "1faea", "distorted face", "🫪"),
        FaceEntry("outkast_pleading", "1f97a", "pleading face", "🥺"),
        FaceEntry("outkast_holding_back_tears", "1f979", "face holding back tears", "🥹"),
        FaceEntry("outkast_frowning_open_mouth", "1f626", "frowning face with open mouth", "😦"),
        FaceEntry("outkast_anguished", "1f627", "anguished face", "😧"),
        FaceEntry("outkast_fearful", "1f628", "fearful face", "😨"),
        FaceEntry("outkast_anxious_sweat", "1f630", "anxious face with sweat", "😰"),
        FaceEntry("outkast_sad_but_relieved", "1f625", "sad but relieved face", "😥"),
        FaceEntry("outkast_crying", "1f622", "crying face", "😢"),
        FaceEntry("outkast_loudly_crying", "1f62d", "loudly crying face", "😭"),
        FaceEntry("outkast_screaming_in_fear", "1f631", "face screaming in fear", "😱"),
        FaceEntry("outkast_confounded", "1f616", "confounded face", "😖"),
        FaceEntry("outkast_persevering", "1f623", "persevering face", "😣"),
        FaceEntry("outkast_disappointed", "1f61e", "disappointed face", "😞"),
        FaceEntry("outkast_downcast_sweat", "1f613", "downcast face with sweat", "😓"),
        FaceEntry("outkast_weary", "1f629", "weary face", "😩"),
        FaceEntry("outkast_tired", "1f62b", "tired face", "😫"),
        FaceEntry("outkast_yawning", "1f971", "yawning face", "🥱"),
        FaceEntry("outkast_steam_from_nose", "1f624", "face with steam from nose", "😤"),
        FaceEntry("outkast_enraged", "1f621", "enraged face", "😡"),
        FaceEntry("outkast_angry", "1f620", "angry face", "😠"),
        FaceEntry("outkast_symbols_on_mouth", "1f92c", "face with symbols on mouth", "🤬"),
        FaceEntry("outkast_horns", "1f608", "smiling face with horns", "😈"),
        FaceEntry("outkast_angry_horns", "1f47f", "angry face with horns", "👿"),
        FaceEntry("outkast_skull", "1f480", "skull", "💀"),
        FaceEntry("outkast_skull_crossbones", "2620-fe0f", "skull and crossbones", "☠️"),
        FaceEntry("outkast_pile_of_poo", "1f4a9", "pile of poo", "💩"),
        FaceEntry("outkast_clown", "1f921", "clown face", "🤡"),
        FaceEntry("outkast_ogre", "1f479", "ogre", "👹"),
        FaceEntry("outkast_goblin", "1f47a", "goblin", "👺"),
        FaceEntry("outkast_ghost", "1f47b", "ghost", "👻"),
        FaceEntry("outkast_alien", "1f47d", "alien", "👽"),
        FaceEntry("outkast_alien_monster", "1f47e", "alien monster", "👾"),
        FaceEntry("outkast_robot", "1f916", "robot", "🤖"),
        FaceEntry("outkast_grinning_cat", "1f63a", "grinning cat", "😺"),
        FaceEntry("outkast_grinning_cat_eyes", "1f638", "grinning cat with smiling eyes", "😸"),
        FaceEntry("outkast_cat_tears_of_joy", "1f639", "cat with tears of joy", "😹"),
        FaceEntry("outkast_cat_heart_eyes", "1f63b", "smiling cat with heart-eyes", "😻"),
        FaceEntry("outkast_cat_wry_smile", "1f63c", "cat with wry smile", "😼"),
        FaceEntry("outkast_kissing_cat", "1f63d", "kissing cat", "😽"),
        FaceEntry("outkast_weary_cat", "1f640", "weary cat", "🙀"),
        FaceEntry("outkast_crying_cat", "1f63f", "crying cat", "😿"),
        FaceEntry("outkast_pouting_cat", "1f63e", "pouting cat", "😾"),
        FaceEntry("outkast_see_no_evil_monkey", "1f648", "see-no-evil monkey", "🙈"),
        FaceEntry("outkast_hear_no_evil_monkey", "1f649", "hear-no-evil monkey", "🙉"),
        FaceEntry("outkast_speak_no_evil_monkey", "1f64a", "speak-no-evil monkey", "🙊"),
    )

    val emojis: List<CustomEmoji> = entries.map { CustomEmoji(shortcode = it.shortcode, url = it.url) }

    private val assetUrisByUrl: Map<String, String> = entries.associate { it.url to it.assetUri }
    private val searchTextByUrl: Map<String, String> = entries.associate {
        it.url to "${it.name} ${it.unicodeEmoji} ${it.shortcode}"
    }

    fun localAssetUriFor(url: String): String? = assetUrisByUrl[url]

    fun searchTextFor(url: String): String? = searchTextByUrl[url]
}
