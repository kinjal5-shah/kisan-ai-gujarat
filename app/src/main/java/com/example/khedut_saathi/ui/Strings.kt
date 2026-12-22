package com.example.khedut_saathi.ui

/** Minimal i18n table for the UI (en / gu). */
object S {
    private val t = mapOf(
        "app" to ("Khedut Saathi" to "ખેડૂત સાથી"),
        "offline" to ("Offline" to "ઑફલાઇન"),
        "online" to ("Online" to "ઓનલાઇન"),
        "chat" to ("Ask" to "પૂછો"),
        "form" to ("Survey" to "સર્વે"),
        "perf" to ("Performance" to "પ્રદર્શન"),
        "settings" to ("Settings" to "સેટિંગ્સ"),
        "ask_hint" to ("Ask about crops, sowing, pests…" to "પાક, વાવણી, જીવાત વિશે પૂછો…"),
        "send" to ("Send" to "મોકલો"),
        "stop" to ("Stop" to "રોકો"),
        "sources" to ("Sources" to "સ્રોત"),
        "welcome" to ("Ask any farming question. Answers come from the offline knowledge pack, with sources." to
                "ખેતી વિશે કોઈપણ પ્રશ્ન પૂછો. જવાબ ઑફલાઇન જ્ઞાન-પેકમાંથી સ્રોત સાથે મળશે."),
        "describe" to ("Describe the field (e.g. \"My name is Ramesh, village Jetpur, groundnut on 3 acres, kharif, drip, sown today\")" to
                "ખેતર વિશે જણાવો (દા.ત. \"મારું નામ રમેશ, ગામ જેતપુર, ૩ એકરમાં મગફળી, ખરીફ, ટપક, આજે વાવણી\")"),
        "fill" to ("Fill form" to "ફોર્મ ભરો"),
        "save" to ("Save survey" to "સર્વે સાચવો"),
        "clear" to ("Clear" to "સાફ કરો"),
        "missing" to ("Fill required fields first" to "પહેલાં જરૂરી વિગતો ભરો"),
        "saved" to ("Saved offline. Will sync when connected." to "ઑફલાઇન સાચવ્યું. નેટ મળતાં સિંક થશે."),
    )

    fun get(key: String, lang: String) = t[key]?.let { if (lang == "gu") it.second else it.first } ?: key
}
