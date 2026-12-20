package app.mpvnova.player.lingo.morph

import java.util.Locale

/** Language-specific word forms worth showing next to a translation. */
interface WordForms {
    /** Dictionary form of an inflected word if known ("blew" -> "blow"), else null. */
    fun baseOf(word: String): String?

    /** Forms to display for a dictionary form ("blow" -> [blow, blew, blown]), or null. */
    fun formsOf(base: String): List<String>?

    companion object {
        /** Forms support for [language], or null if there is none yet. */
        fun forLanguage(language: String?): WordForms? = when (language) {
            "en", null -> EnglishForms
            else -> null
        }
    }
}

/**
 * English irregular verbs: base · past simple · past participle. Regular verbs are left
 * out on purpose (their forms are predictable). Alternatives are separated by '/'.
 */
object EnglishForms : WordForms {
    private val table: Map<String, List<String>> by lazy {
        IRREGULAR_VERBS.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }.associate { row ->
            val forms = row.split(' ').filter { it.isNotEmpty() }
            forms[0] to forms
        }
    }

    private val formToBase: Map<String, String> by lazy {
        val map = HashMap<String, String>()
        for ((base, forms) in table) {
            forms.drop(1).flatMap { it.split('/') }.forEach { form -> if (form != base) map.putIfAbsent(form, base) }
        }
        map
    }

    // A word that is itself a base verb stays as is ("saw", "lay"); callers prefer the
    // dictionary's own base form anyway, this is only for offline results.
    override fun baseOf(word: String): String? {
        val key = word.lowercase(Locale.ROOT)
        return if (key in table) null else formToBase[key]
    }

    override fun formsOf(base: String): List<String>? =
        table[base.lowercase(Locale.ROOT)]?.map { it.replace("/", " / ") }

    private const val IRREGULAR_VERBS = """
        arise arose arisen
        awake awoke awoken
        be was/were been
        bear bore borne
        beat beat beaten
        become became become
        begin began begun
        bend bent bent
        bet bet bet
        bid bid bid
        bind bound bound
        bite bit bitten
        bleed bled bled
        blow blew blown
        break broke broken
        breed bred bred
        bring brought brought
        broadcast broadcast broadcast
        build built built
        burn burnt/burned burnt/burned
        burst burst burst
        buy bought bought
        cast cast cast
        catch caught caught
        choose chose chosen
        cling clung clung
        come came come
        cost cost cost
        creep crept crept
        cut cut cut
        deal dealt dealt
        dig dug dug
        dive dove/dived dived
        do did done
        draw drew drawn
        dream dreamt/dreamed dreamt/dreamed
        drink drank drunk
        drive drove driven
        dwell dwelt dwelt
        eat ate eaten
        fall fell fallen
        feed fed fed
        feel felt felt
        fight fought fought
        find found found
        flee fled fled
        fling flung flung
        fly flew flown
        forbid forbade forbidden
        forecast forecast forecast
        forget forgot forgotten
        forgive forgave forgiven
        freeze froze frozen
        get got got/gotten
        give gave given
        go went gone
        grind ground ground
        grow grew grown
        hang hung hung
        have had had
        hear heard heard
        hide hid hidden
        hit hit hit
        hold held held
        hurt hurt hurt
        keep kept kept
        kneel knelt knelt
        know knew known
        lay laid laid
        lead led led
        lean leant/leaned leant/leaned
        leap leapt/leaped leapt/leaped
        learn learnt/learned learnt/learned
        leave left left
        lend lent lent
        let let let
        lie lay lain
        light lit lit
        lose lost lost
        make made made
        mean meant meant
        meet met met
        mislead misled misled
        mistake mistook mistaken
        overcome overcame overcome
        overtake overtook overtaken
        pay paid paid
        prove proved proven/proved
        put put put
        quit quit quit
        read read read
        rid rid rid
        ride rode ridden
        ring rang rung
        rise rose risen
        run ran run
        saw sawed sawn
        say said said
        see saw seen
        seek sought sought
        sell sold sold
        send sent sent
        set set set
        sew sewed sewn
        shake shook shaken
        shed shed shed
        shine shone shone
        shoot shot shot
        show showed shown
        shrink shrank shrunk
        shut shut shut
        sing sang sung
        sink sank sunk
        sit sat sat
        sleep slept slept
        slide slid slid
        sling slung slung
        slit slit slit
        smell smelt/smelled smelt/smelled
        sow sowed sown
        speak spoke spoken
        speed sped sped
        spell spelt/spelled spelt/spelled
        spend spent spent
        spill spilt/spilled spilt/spilled
        spin spun spun
        spit spat spat
        split split split
        spoil spoilt/spoiled spoilt/spoiled
        spread spread spread
        spring sprang sprung
        stand stood stood
        steal stole stolen
        stick stuck stuck
        sting stung stung
        stink stank stunk
        stride strode stridden
        strike struck struck
        string strung strung
        strive strove striven
        swear swore sworn
        sweep swept swept
        swell swelled swollen
        swim swam swum
        swing swung swung
        take took taken
        teach taught taught
        tear tore torn
        tell told told
        think thought thought
        throw threw thrown
        thrust thrust thrust
        tread trod trodden
        undergo underwent undergone
        understand understood understood
        undertake undertook undertaken
        upset upset upset
        wake woke woken
        wear wore worn
        weave wove woven
        weep wept wept
        wet wet wet
        win won won
        wind wound wound
        withdraw withdrew withdrawn
        wring wrung wrung
        write wrote written
    """
}
