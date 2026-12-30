package com.example.datalocal

import com.example.modelcatalog.ModelCatalogRegistry

internal object CyberXlLoras {
    const val MODEL = ModelCatalogRegistry.ID_CYBER_XL_LORA
    data class Entry(
        val sourceId: Int, val version: Int, val fileId: Int, val title: String, val release: String,
        val original: String, val mib: Int, val hash: String, val keywords: String
    ) {
        val file = "cyber-sdxl-$version.safetensors"
        val category = when (version) {
            135867, 183635, 515706 -> "Chi tiết và chất da"
            294259, 139194 -> "Bàn tay và bàn chân"
            993780, 177674, 192137, 223690, 182404 -> "18+ · Hình thể"
            else -> "18+ · NSFW"
        }
        val strength = when (version) {
            135867 -> 1.0f
            183635, 515706 -> 0.4f
            294259, 139194 -> 0.5f
            993780 -> 0.7f
            else -> 0.65f
        }
    }

    val entries = listOf(
        Entry(144203, 160230, 120545, "NSFW POV All In One SDXL", "v1.0 (Mini 74MB Version)",
            "NsfwPovAllInOneLoraSdxl-000009MINI.safetensors", 72, "97557818b37b317f3a56d99a7da109bc142eaff8b3a5ca8aca96c6d1001330cf",
            "blowjob, butterfly sex, cumshot, doggy style, fivesome, foodtease, foursome, handjob, licking cock, orgasming, reverse gang bang, reversecowgirl, riding cowgirl, self stroking, sidefuck, teasing, threesome, titty fucking, undressing"),
        Entry(125565, 137178, 100312, "POV Doggystyle SDXL 1.0", "v1.0",
            "dggy.safetensors", 435, "e66b792451eb28f12d1399c6a7cd680d7bdb60ca6c39a5229ca1788e08aeb5f8",
            "dggy, girl, pov, penis"),
        Entry(128383, 140555, 103258, "POV Missionary SDXL 1.0", "v1.0",
            "pm1s.safetensors", 435, "44873ecf749ba79fa38adede6d73fe901c26fb818d290fa9fd337733ee94d394",
            "pm1s, girl, pov, penis"),
        Entry(136849, 150991, 112296, "bondage 来吧 go BDSM, lora for Moss Qwen21 ZiB F1 & XL", "SDXL v1.0",
            "bdsm_SDXL_1_.safetensors", 218, "cf706ac86bdffb350fccdec9f77a69fc305414d44bbdd28552d308b986a82068",
            "rope, black tape gag, bondage"),
        Entry(517182, 574719, 490151, "Pussy on Pussy | Ass on Ass", "v1.0-XL",
            "Pussy on Pussy.safetensors", 435, "d4f2fe552dc9233f85f0f87007c85c1f9595b3ded8dc99d3caee58fcdaddefa1",
            "Pussy on Pussy, Symmetrical Pussy"),
        Entry(216129, 243570, 188538, "Nude XL", "v1.0",
            "NudeXL.safetensors", 870, "5ecc5c01c891354293ff63a789d5ca22c17234f23c4809f51b963cc920f475ff",
            "girl, realistic, open mouth, tongue out, breasts, photo, ass, pussy, nude, uncensored"),
        Entry(9025, 177674, 135846, "Nudify XL: Better Bodies", "v1 Lite",
            "nudify_xl_lite.safetensors", 435, "dcc6ced0bfcdff1f80eba6b21a9097906e3dfe37b50518ff100618eecb6a5e3d",
            "large breasts, nude"),
        Entry(161061, 660882, 575875, "RealDownblouseXL - Downblouse & Nipslip LoRA for SDXL 1.0", "v3.0",
            "RealDownblouseXLv3.safetensors", 218, "4990a37017be3e94564c00d0a82367c2ae0e6713dfa9df25e390b139522755e5",
            "downblouse"),
        Entry(171014, 192137, 146916, "Nipples XL", "v0.5 Betta",
            "Nipples XL.safetensors", 164, "5cb7e829c35807a5de311680440f2be873c5f69ea650f113d75df1d862673494",
            "puffy nipples, dark nipples, ghost nipples, wide nipples"),
        Entry(198822, 223690, 172462, "breasts silhouette XL", "v1.0",
            "breasts silhouette XL.safetensors", 163, "9f8b8f3cdf7cf2a65093e42da80bc4aedcc52dbf5569563f60d6f3c4632e7d0b",
            "breasts silhouette"),
        Entry(112299, 182404, 140036, "Labiaplasty Innie Pussy Adjuster", "v2.0 SDXL",
            "m99_labiaplasty_pussy_2_sdxl.safetensors", 160, "a10aeb545b2bb0461dab1c92382e839902f5644aeb0d8a0bffbbbff5bc286334",
            ""),
        Entry(131822, 993780, 899622, "Perfect Round Ass | olaz", "v1.1 SDXL",
            "roundassv11_SDXL.safetensors", 55, "600b063833dcaf342d17763ec3deb28c1296c551d469fd52dec87eb6ca9c3518",
            "round ass"),
        Entry(117603, 127928, 92567, "Finenude", "v0.2",
            "finenude_v0_2a.safetensors", 376, "961aa6a5a9c16b0f2a1dd129a9336a157e90d83c594e0b7df6374ab5e8073819",
            "woman"),
        Entry(527270, 585844, 501169, "Pull Down Pantyhose", "v1.0-Sdxl",
            "Pull Down Pantyhose.safetensors", 435, "c40f6331137e8affb9ac074e3411034714abf85284496d59feb3d52aaad9873e",
            "Pull Down Pantyhose, Pull by Self, Pull by Others, Cum in Pantyhose"),
        Entry(527515, 586105, 501430, "Pull Down Skirt", "v1.0-Sdxl",
            "Pull Down Skirt.safetensors", 435, "a698c3883d126e62c3a0e6b79501649c0cc2c1870e19ae7080e5acdacd02592e",
            "Pull Down Panty, Pull by Self, Pull by Others, Pull Aside, Cum in Panty"),
        Entry(558851, 622147, 537138, "Cum Donate Assist", "v1.0-XL",
            "CUM DONATION ASSISTANCE.safetensors", 435, "5a8e1f993e2744ff4883f9f55ccb9ee81e64b5d8b09ecbce1942e96f3997f559",
            "CUM DONATION ASSISTANCE, FELLATIO, TITS SEX, HANDJOB, FOOTJOB, AFTER VAGINAL"),
        Entry(261532, 295017, 232235, "Victorias Secret (Very Sexy Strappy Bodysuit) [SDXL & Flux]", "Strappy Bodysuit SDXL",
            "secret_very_sexy_ep_7.safetensors", 218, "8ca768d94b083350af3cbfab0667d104c57ca878c4c475040d42dc17ac11fc1d",
            "secret"),
        Entry(127238, 139194, 102109, "real_feet_xl", "v1.0",
            "RealFeet_xl_v1.safetensors", 41, "fe8b4a8d4b1770c665c90cf7fde123f5a62879f458fa8a06998553b6a1380f5f",
            "feet"),
        Entry(122359, 135867, 99264, "Detail Tweaker XL", "v1.0",
            "add-detail-xl.safetensors", 218, "0d9bd1b873a7863e128b4672e3e245838858f71469a3cec58123c16c06f83bd7",
            ""),
        Entry(260852, 294259, 231583, "Hand Detail FLUX & XL", "v2.0",
            "detailed_hands-000002.safetensors", 55, "74bf04cb1e0e76556694be03bc0dca928eedc4d53923fbc5d4a7fd07fcb63226",
            "hand"),
        Entry(162967, 183635, 141047, "Detail Enhancer (SDXL)", "light",
            "XDetail_light.safetensors", 109, "a22ad108f68e61b79369a80b9e91484d200dffc4d0ddffcd4e325ad1a2869372",
            ""),
        Entry(463394, 515706, 434074, "textured skin", "textured skin",
            "textured_skin.safetensors", 218, "28e3ae06809f5f007d6de27b03083b5135b3bde7b84cf5a3c7d166d09a8f8ab7",
            ""),
    )
    val byFile = entries.associateBy { it.file }
}
