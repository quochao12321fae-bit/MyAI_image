package com.example.ai

/**
 * Deterministic intake guard, NOT a VLM or substitute for visual inference.
 * No translation, image observations, new subjects or secret prompt rewrites.
 * Used once before choosing any SD/DiT backend.
 */
object RequestConstraintPolicy {
    data class Intake(
        val verbatimPrompt: String,
        val literalTokens: List<String>,
        val preserveExact: Boolean,
        val exactTypography: Boolean,
        val webSearchQuery: String?,
        val notices: List<String>
    )

    private val preserve = Regex(
        "(?iu)(giữ\\s+(nguyên|chính\\s+xác)|không\\s+(được\\s+)?(thay\\s+đổi|sửa|đổi)|" +
            "bảo\\s+toàn|保持不变|保留原|不要修改|原样保留|精确保留|" +
            "preserve\\s+(exactly|the\\s+original|all\\s+details)|keep\\s+(unchanged|exactly|original)|" +
            "do\\s+not\\s+(change|alter|modify)|unchanged|" +
            "manter\\s+(original|exatamente|inalterado)|preservar\\s+(exatamente|o\\s+original|logotipo)|" +
            "não\\s+(alterar|mudar|modificar)|inalterado)"
    )
    private val typography = Regex("(?iu)(logo|logotipo|ícone|icon|mã\\s*(đổi\\s*thưởng|code|số)?|chữ|ký\\s*tự|văn\\s*bản|文字|字体|兑换码|编号|标志|text|texto|code|código|wording|lettering)")
    private val quoted = Regex("[\"“”'‘’`「」『』]([^\"“”'‘’`「」『』\\r\\n]{1,120})[\"“”'‘’`「」『』]")
    private val code = Regex("(?<![\\p{L}\\p{N}])[A-Z0-9]{4,18}(?![\\p{L}\\p{N}])")
    private val search = Regex(
        "(?iu)(?:^|[.。;；!?\\n])\\s*(?:hãy\\s+|por\\s+favor\\s+)?(?:tìm\\s+(?:trên\\s+)?(?:internet|mạng|web)|" +
            "tra\\s+cứu(?:\\s+trực\\s+tuyến)?|search(?:\\s+(?:the\\s+)?web)?(?:\\s+for)?|" +
            "look\\s+up|pesquisar\\s+na\\s+(?:internet|web)|buscar\\s+na\\s+(?:internet|web)|" +
            "搜索(?:网络)?|上网查询|查找(?:最新)?)\\s*[:：,，-]?\\s*(.{3,180})"
    )
    private val freshness = Regex("(?iu)(mới\\s+nhất|hiện\\s+tại|hôm\\s+nay|latest|current|today|up.to.date|mais\\s+recente|atual|hoje|最新|目前|今天)")

    fun inspect(text: String, referenceCount: Int): Intake {
        val exact = text.trim()
        require(exact.length in 1..16000) { "Prompt must be between 1 and 16000 characters" }
        val keep = preserve.containsMatchIn(exact)
        val preciseText = keep && typography.containsMatchIn(exact)
        val literals = linkedSetOf<String>()
        quoted.findAll(exact).forEach { match ->
            match.groupValues[1].trim().takeIf { it.isNotBlank() }?.let { literals.add(it) }
        }
        code.findAll(exact).forEach { match ->
            val word = match.value
            if (word.any(Char::isDigit) && word.any(Char::isLetter)) literals.add(word)
        }
        val webExplicit = search.find(exact)?.groupValues?.getOrNull(1)
            ?.replace(Regex("[\\r\\n]+"), " ")?.trim()?.take(160)
            ?.takeIf { it.isNotBlank() }
        val notices = buildList {
            if (keep && referenceCount == 0) add("Yêu cầu giữ nguyên chi tiết nhưng chưa có ảnh nguồn.")
            if (keep && referenceCount > 0) add("Giữ nguyên chính xác cần dùng mask/ghép ảnh gốc; chỉ thêm chữ 'preserve' vào prompt là không đủ.")
            if (preciseText) add("Chữ, mã và logo phải được lấy từ nguồn hoặc render riêng; diffusion không bảo đảm đúng ký tự.")
            if (freshness.containsMatchIn(exact) && webExplicit == null)
                add("Có thông tin có thể thay đổi theo thời gian. Chỉ tra cứu khi người dùng yêu cầu rõ hoặc chấp thuận truy vấn.")
        }
        return Intake(exact, literals.take(24), keep, preciseText, webExplicit, notices)
    }

    /** Prevent silent removal or corruption of exact literals when a draft is approved. */
    fun missingLiterals(intake: Intake, proposedPrompt: String): List<String> =
        intake.literalTokens.filterNot { proposedPrompt.contains(it, ignoreCase = false) }
}
