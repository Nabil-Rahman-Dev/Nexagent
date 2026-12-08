package com.nabil.nexagnet.ai.brain

/** What kind of help a request needs. Drives model choice and which specialist instructions the brain gets. */
enum class TaskKind { CHAT, DEVICE_ACTION, RESEARCH, DEVELOPER, SECURITY, VISION, AUTOMATION }

/** Fast, offline, rule-based classification (English + Bangla). Costs no network round trip. */
object TaskClassifier {
    private val ic = RegexOption.IGNORE_CASE

    private val security = Regex(
        """\b(security|vulnerab\w*|cve|owasp|tls|ssl|certificate|permission audit|checksum|exploit|malware|firewall|encrypt\w*)\b|নিরাপত্তা|সিকিউরিটি""",
        ic
    )
    private val developer = Regex(
        """\b(code|coding|kotlin|python|java|javascript|bug|debug|compile|compiler|gradle|stack ?trace|exception|refactor|github|repo|repository|api|json|yaml|function|class|regex)\b|কোড|ডিবাগ|প্রোগ্রাম""",
        ic
    )
    private val automation = Regex(
        """\b(every (day|morning|night|hour|week)|schedule|remind\w*|routine|workflow|automate|repeat|loop)\b|প্রতিদিন|রুটিন|লুপ""",
        ic
    )
    private val vision = Regex(
        """\b(screenshot|image|photo|picture|ocr|qr|scan|read (this|the) screen|what('s| is) on (my )?screen)\b|স্ক্রিনশট|ছবি""",
        ic
    )
    private val device = Regex(
        """\b(open|call|dial|send|text|message|play|pause|alarm|timer|turn (on|off)|flashlight|volume|brightness|wifi|bluetooth|navigate|search|click|tap|scroll|install|uninstall)\b|খোলো|কল|মেসেজ|চালাও|বন্ধ|অন|অফ""",
        ic
    )
    private val research = Regex(
        """\b(research|explain|compare|difference between|summar\w+|latest|news|pros and cons)\b|ব্যাখ্যা|তুলনা|গবেষণা""",
        ic
    )

    fun classify(text: String): TaskKind = when {
        security.containsMatchIn(text) -> TaskKind.SECURITY
        developer.containsMatchIn(text) -> TaskKind.DEVELOPER
        automation.containsMatchIn(text) -> TaskKind.AUTOMATION
        vision.containsMatchIn(text) -> TaskKind.VISION
        device.containsMatchIn(text) -> TaskKind.DEVICE_ACTION
        research.containsMatchIn(text) -> TaskKind.RESEARCH
        else -> TaskKind.CHAT
    }

    /** Kinds that deserve the stronger model even in fast (Normal) mode. */
    fun needsStrongModel(kind: TaskKind): Boolean =
        kind == TaskKind.RESEARCH || kind == TaskKind.DEVELOPER || kind == TaskKind.SECURITY
}

/** Specialist behaviour added to the brain prompt for the kind of request (Research, Developer, Security ...). */
object SpecialistRoles {
    fun instructionsFor(kind: TaskKind): String = when (kind) {
        TaskKind.RESEARCH ->
            "SPECIALIST: Research. Give accurate, well-structured answers; compare options, state uncertainty honestly and never " +
                "invent facts or sources. Keep the spoken version short and offer more detail on request."
        TaskKind.DEVELOPER ->
            "SPECIALIST: Developer. Give correct, minimal, working code and explain the cause of bugs. Never claim code was run or " +
                "tested when it was not. Changes to the owner's files must be shown as a preview for approval, never applied silently."
        TaskKind.SECURITY ->
            "SPECIALIST: Security (defensive only). Help with log analysis, TLS/certificate checks, permission and dependency review, " +
                "hardening and reports, for systems the owner owns or is authorized to test. Decline offensive or unauthorized requests " +
                "(attacking other people's systems, malware, stealing credentials) and offer a defensive alternative."
        TaskKind.VISION ->
            "SPECIALIST: Vision. Use the screen context (and the screenshot if provided) to describe the screen, read text, spot errors " +
                "or interpret the UI. Say plainly what you can and cannot see."
        TaskKind.AUTOMATION ->
            "SPECIALIST: Automation. Turn the request into a clear repeatable routine, run it, and offer to save the sequence with " +
                "create_macro so it can be repeated or looped."
        TaskKind.CHAT, TaskKind.DEVICE_ACTION -> ""
    }
}
