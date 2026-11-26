package app.amethyst.core

import app.amethyst.core.settings.WritingStyle
import app.amethyst.core.text.CleanupGuard
import app.amethyst.core.text.CleanupGuard.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CleanupGuardTest {

    private fun verdict(
        original: String,
        cleaned: String,
        style: WritingStyle = WritingStyle.AS_SPOKEN,
        ownInstruction: Boolean = false,
        language: String? = null,
    ) = CleanupGuard.verdict(original, cleaned, style, ownInstruction, language)

    @Test
    fun `a plain tidy-up passes`() {
        assertEquals(Verdict.OK, verdict("ähm ich komme morgen nicht aber übermorgen", "Ich komme morgen nicht, aber übermorgen."))
        assertEquals(Verdict.OK, verdict("nur wenn es nicht regnet", "Nur wenn es nicht regnet."))
        assertEquals(Verdict.OK, verdict("ohne zucker bitte", "Ohne Zucker, bitte."))
        assertEquals(Verdict.OK, verdict("i don't think we should go there", "I don't think we should go there."))
    }

    @Test
    fun `a stuttered negation the cleanup drops is still the same negation`() {
        assertEquals(Verdict.OK, verdict("das ist nicht nicht so einfach", "Das ist nicht so einfach."))
        assertEquals(Verdict.OK, verdict("ich hab keine, keine zeit dafür gehabt", "Ich hab keine Zeit dafür gehabt."))
        // Two apart are two.
        assertEquals(Verdict.NEGATION_DROPPED, verdict("nicht heute und nicht morgen", "Heute und nicht morgen."))
    }

    @Test
    fun `five minutes of german, tidied, pass`() {
        val (spoken, tidied) = LongDictation.german()
        assertTrue(spoken.length in 4_500..6_500, "${spoken.length} characters")
        assertEquals(Verdict.OK, verdict(spoken, tidied))
        assertEquals(Verdict.OK, verdict(spoken, tidied, language = "de"))
    }

    @Test
    fun `a dropped negation is rejected`() {
        assertEquals(Verdict.NEGATION_DROPPED, verdict("ich komme morgen nicht", "Ich komme morgen."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("einen kaffee ohne zucker bitte", "Einen Kaffee mit Zucker, bitte."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("ich habe keine zeit dafür heute", "Ich habe Zeit dafür heute."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("we should never do that again", "We should do that again."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("i don't want this anymore", "I want this anymore."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("there is no milk left in the fridge", "There is milk left in the fridge."))
    }

    @Test
    fun `the German noun Not is no English not`() {
        // Seen on the Pixel 2026-11-24: "Klappt das?" heard as "Not das." - the cleanup that
        // fixed it was refused as a dropped negation.
        assertEquals(0, CleanupGuard.negations("Das ist ein Test. Not das.", language = "de"))
        assertEquals(Verdict.OK, verdict("das ist ein test von baby not das", "Das ist ein Test von Baby. Klappt das?", language = "de"))
        assertEquals(Verdict.OK, verdict("in der not frisst der teufel fliegen", "In der Not frisst der Teufel Fliegen."))
        // English keeps its "not".
        assertEquals(1, CleanupGuard.negations("I do not know.", language = "en"))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("i do not want this", "I want this.", language = "en"))
    }

    @Test
    fun `an added negation is rejected, a correction marker or not`() {
        assertEquals(Verdict.NEGATION_ADDED, verdict("ich komme morgen", "Ich komme morgen nicht."))
        assertEquals(Verdict.NEGATION_ADDED, verdict("um drei nee um vier komme ich", "Um vier komme ich nicht."))
        assertEquals(Verdict.NEGATION_ADDED, verdict("i can do it", "I can't do it."))
    }

    @Test
    fun `a negation that only changes its form passes`() {
        assertEquals(Verdict.OK, verdict("ich hab nicht zeit", "Ich hab keine Zeit."))
        assertEquals(CleanupGuard.negations("I do not know."), CleanupGuard.negations("I don't know."))
        assertEquals(CleanupGuard.negations("I can not come."), CleanupGuard.negations("I cannot come."))
    }

    @Test
    fun `no or nein that answers is content, not a negation to keep count of`() {
        assertEquals(0, CleanupGuard.negations("Nein, das passt."))
        assertEquals(0, CleanupGuard.negations("No, that's fine."))
        assertEquals(1, CleanupGuard.negations("I have no idea."))
        assertEquals(1, CleanupGuard.negations("Nein, ich habe keine Zeit."))
        assertEquals(Verdict.OK, verdict("nein ich habe keine zeit", "Nein, ich habe keine Zeit."))
        assertEquals(Verdict.OK, verdict("no i don't think so", "No, I don't think so."))
    }

    @Test
    fun `a self-correction may drop the taken-back negation or number`() {
        // The case from docs/OPEN.md.
        assertEquals(
            Verdict.OK,
            verdict(
                "bitte ein paar Namen raus, ohne Überprüfung erstmal. Nein, obwohl, stopp, mach mit Überprüfungen",
                "Bitte ein paar Namen raus, mit Überprüfungen.",
            ),
        )
        assertEquals(Verdict.OK, verdict("lass uns um drei treffen nee stopp um vier", "Lass uns um vier treffen."))
        assertEquals(Verdict.OK, verdict("send it at three no wait at four", "Send it at four."))
        assertEquals(Verdict.OK, verdict("ich komme um drei, nein, um vier", "Ich komme um vier."))
        assertEquals(Verdict.OK, verdict("wir brauchen zwei ich meine drei stühle", "Wir brauchen drei Stühle."))
        assertEquals(Verdict.OK, verdict("das geht nicht, quatsch, das geht doch", "Das geht doch."))
        // The eval in 18 languages (2026-11-26): taken back rightly and thrown away before.
        assertEquals(Verdict.OK, verdict("el pedido llega el martes no perdón el miércoles", "El pedido llega el miércoles."))
        assertEquals(Verdict.OK, verdict("toplantı salı günü yok hayır çarşamba günü", "Toplantı çarşamba günü."))
    }

    @Test
    fun `an interjection without its comma is no correction`() {
        // Missed, the dictation goes in as said - safe. "Send it just to Sarah." stays refused.
        assertEquals(Verdict.LENGTH, verdict("send it to the whole team actually just to sarah", "Send it just to Sarah."))
        for (text in listOf("um drei obwohl um vier", "Ich komme nicht obwohl ich will", "I actually like it", "I don't actually have 3 tickets")) {
            assertFalse(CleanupGuard.hasCorrectionMarker(text), text)
        }
        assertEquals(Verdict.NEGATION_DROPPED, verdict("I don't actually have 3 tickets", "I actually have 3 tickets."))
    }

    @Test
    fun `an article or a verb after an interjection is no correction, so a lost negation or number is caught`() {
        // The review of 2026-11-26: each passed while articles counted as the start of a replacement.
        assertEquals(
            Verdict.NEGATION_DROPPED,
            verdict("ich habe die tabletten nicht genommen obwohl die ärztin es gesagt hat", "Ich habe die Tabletten genommen, obwohl die Ärztin es gesagt hat."),
        )
        assertEquals(Verdict.NEGATION_DROPPED, verdict("ich bin nicht im büro ich warte im café", "Ich bin im Büro, ich warte im Café."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("i can't make it to the meeting sorry the train is late", "I can make it to the meeting, sorry, the train is late."))
        assertEquals(
            Verdict.NEGATION_DROPPED,
            verdict("i haven't sent the invoice to the client actually the client already paid", "I have sent the invoice to the client. Actually, the client already paid."),
        )
        assertEquals(
            Verdict.NUMBER_DROPPED,
            verdict("ich habe 3 pakete für die firma bekommen sorry die lieferung war spät", "Ich habe Pakete für die Firma bekommen, sorry, die Lieferung war spät."),
        )
        assertEquals(Verdict.NEGATION_DROPPED, verdict("i can't make it to the meeting sorry to say", "I can make it to the meeting, sorry to say."))
    }

    @Test
    fun `stop in an English sentence is the verb, not a correction`() {
        // The app review of 2026-11-26.
        assertEquals(Verdict.NEGATION_DROPPED, verdict("i can't stop thinking about it when the bus is late", "I can stop thinking about it when the bus is late."))
        assertEquals(Verdict.NUMBER_DROPPED, verdict("we need 3 rooms where the bus will stop for the night", "We need rooms where the bus will stop for the night."))
        // Whisper's "Stop" for a spoken German "stopp" still takes back.
        assertEquals(Verdict.OK, verdict("Lass uns doch heute um 2 an die Stop um 4 Uhr am Bahnhof treffen", "Lass uns doch heute um 4 Uhr am Bahnhof treffen."))
    }

    @Test
    fun `ordinary sentences with actually or obwohl keep every negation and number`() {
        // The re-review of 2026-11-26: each passed while "actually" and "obwohl" took back without a comma.
        val cases = listOf(
            "i won't be in the office tomorrow i'll actually be in munich" to "I'll be in the office tomorrow, I'll actually be in Munich.",
            "i'm not going to the gym today i'm actually going to the park" to "I'm going to the gym today, I'm actually going to the park.",
            "i was not at home i was actually at work" to "I was at home, I was actually at work.",
            "we didn't stay in the hotel we actually stayed in a tent" to "We stayed in the hotel, we actually stayed in a tent.",
            "Ich war nicht im Büro, obwohl es im Kalender stand." to "Ich war im Büro, obwohl es im Kalender stand.",
            "ich kann nicht zu dir kommen obwohl ich zu dir wollte" to "Ich kann zu dir kommen, obwohl ich zu dir wollte.",
            "Ich habe nicht mit ihm gesprochen, obwohl ich mit ihr gesprochen habe." to "Ich habe mit ihm gesprochen, obwohl ich mit ihr gesprochen habe.",
            "das paket ist nicht bei der post angekommen obwohl es bei der post abgegeben wurde" to "Das Paket ist bei der Post angekommen, obwohl es bei der Post abgegeben wurde.",
            "Ich kann heute nicht kommen, sorry, mein Zug fällt aus." to "Ich kann heute kommen, sorry, mein Zug fällt aus.",
        )
        for ((said, reply) in cases) assertEquals(Verdict.NEGATION_DROPPED, verdict(said, reply), said)
        assertEquals(Verdict.NUMBER_DROPPED, verdict("i paid 50 euros for the ticket it was actually for two people", "I paid euros for the ticket, it was actually for two people."))
        assertEquals(Verdict.NUMBER_DROPPED, verdict("ich habe 3 tage auf die antwort gewartet obwohl auf der seite 24 stunden stand", "Ich habe Tage auf die Antwort gewartet, obwohl auf der Seite 24 Stunden stand."))
    }

    @Test
    fun `an everyday word that only looks like a correction keeps every check`() {
        // "obwohl" joins a clause here; it takes nothing back.
        assertEquals(Verdict.NEGATION_DROPPED, verdict("Ich komme nicht, obwohl ich will", "Ich komme, obwohl ich will."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("Actually I don't have 3 tickets", "Actually, I have 3 tickets."))
        assertEquals(Verdict.NUMBER_DROPPED, verdict("Actually I don't have 3 tickets", "Actually, I don't have tickets."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("sorry, ich habe keine Zeit", "Sorry, ich habe Zeit."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("I can't come, sorry", "I can come, sorry."))
    }

    @Test
    fun `a correction only takes back what was said before it`() {
        assertEquals(Verdict.OK, verdict("um drei nee stopp um vier", "Um vier."))
        // The replacement is what counts: keeping the version taken back instead is no tidy-up.
        assertEquals(Verdict.NUMBER_DROPPED, verdict("um drei nee stopp um vier", "Um drei."))
        assertEquals(Verdict.NEGATION_DROPPED, verdict("um drei, nein, um vier komme ich nicht", "Um vier komme ich."))
    }

    @Test
    fun `the shorter reply a correction allows needs something taken back`() {
        val original = "sorry, wir treffen uns morgen um acht beim alten bahnhof gleich neben dem kiosk"
        assertEquals(Verdict.LENGTH, verdict(original, "Sorry, wir treffen uns morgen."))
    }

    @Test
    fun `without a correction marker a dropped number is rejected`() {
        assertEquals(Verdict.NUMBER_DROPPED, verdict("wir treffen uns um drei am bahnhof", "Wir treffen uns am Bahnhof."))
        assertEquals(Verdict.NUMBER_DROPPED, verdict("das kostet zwölf euro fünfzig", "Das kostet zwölf Euro."))
        // A "Nein" at the very start answers; it takes nothing back.
        assertEquals(Verdict.NUMBER_DROPPED, verdict("nein wir kommen um acht nicht später", "Nein, wir kommen nicht später."))
    }

    @Test
    fun `a changed or added number is rejected, also after a correction marker`() {
        assertEquals(Verdict.NUMBER_ADDED, verdict("wir treffen uns um drei", "Wir treffen uns um vier."))
        assertEquals(Verdict.NUMBER_ADDED, verdict("wir treffen uns um drei", "Wir treffen uns um 4."))
        assertEquals(Verdict.NUMBER_ADDED, verdict("um drei nee stopp um vier komme ich", "Um fünf komme ich."))
        assertEquals(Verdict.NUMBER_ADDED, verdict("meet me at three", "Meet me at 3:30."))
    }

    @Test
    fun `numbers may come back as digits`() {
        assertEquals(Verdict.OK, verdict("wir treffen uns um zehn in raum drei", "Wir treffen uns um 10 in Raum 3."))
        assertEquals(Verdict.OK, verdict("am vierzehnten um halb drei in raum zweihundertvier", "Am 14. um halb drei in Raum 204."))
        assertEquals(Verdict.OK, verdict("zwei komma fünf prozent", "2,5 Prozent"))
        assertEquals(Verdict.OK, verdict("das kostet dreiundzwanzig euro", "Das kostet 23 Euro."))
        assertEquals(Verdict.OK, verdict("im jahr zweitausendsechsundzwanzig", "Im Jahr 2026."))
        assertEquals(Verdict.OK, verdict("tausend euro", "1.000 Euro"))
        assertEquals(Verdict.OK, verdict("das haus kostet dreihundertfünfzigtausend euro", "Das Haus kostet 350.000 Euro."))
        assertEquals(Verdict.OK, verdict("um fünfzehn uhr dreißig", "Um 15:30 Uhr."))
        assertEquals(Verdict.OK, verdict("twenty three people came", "23 people came."))
        assertEquals(Verdict.OK, verdict("two hundred and four", "204"))
        assertEquals(Verdict.OK, verdict("on the fourteenth", "On the 14th."))
        assertEquals(Verdict.OK, verdict("es dauert zweieinhalb stunden", "Es dauert 2,5 Stunden."))
        assertEquals(Verdict.OK, verdict("ich komme um ein uhr", "Ich komme um 1 Uhr."))
        assertEquals(Verdict.OK, verdict("die dritte tür links", "Die 3. Tür links."))
        assertEquals(Verdict.OK, verdict("ruf mich unter null eins sieben sechs an", "Ruf mich unter 0176 an."))
        assertEquals(Verdict.NUMBER_ADDED, verdict("ruf mich unter null eins sieben sechs an", "Ruf mich unter 0167 an."))
    }

    @Test
    fun `number words are read as values`() {
        assertEquals(204L, CleanupGuard.numberWord("zweihundertvier"))
        assertEquals(21L, CleanupGuard.numberWord("einundzwanzig"))
        assertEquals(1100L, CleanupGuard.numberWord("tausendeinhundert"))
        // Hundreds before "tausend".
        assertEquals(200_000L, CleanupGuard.numberWord("zweihunderttausend"))
        assertEquals(300_000L, CleanupGuard.numberWord("dreihunderttausend"))
        assertEquals(350_000L, CleanupGuard.numberWord("dreihundertfünfzigtausend"))
        assertEquals(100_000L, CleanupGuard.numberWord("hunderttausend"))
        assertEquals(203_000L, CleanupGuard.numberWord("zweihundertdreitausend"))
        assertEquals(200_500L, CleanupGuard.numberWord("zweihunderttausendfünfhundert"))
        assertEquals(14L, CleanupGuard.numberWord("vierzehnten"))
        assertEquals(20L, CleanupGuard.numberWord("zwanzigsten"))
        assertEquals(1L, CleanupGuard.numberWord("ersten"))
        assertEquals(20L, CleanupGuard.numberWord("twentieth"))
        for (word in listOf("stunden", "gesundheit", "unter", "winter", "seiten", "hund", "jahrhundert", "erstens", "zweitens", "mitte", "leute")) {
            assertEquals(null, CleanupGuard.numberWord(word), word)
        }
    }

    @Test
    fun `a translation is rejected as a change of language`() {
        assertEquals(Verdict.LANGUAGE, verdict("ich habe heute keine zeit für das meeting", "I have no time for the meeting today."))
        assertEquals(Verdict.LANGUAGE, verdict("I think we should go there with you", "Ich denke, wir sollten mit dir dorthin gehen."))
    }

    @Test
    fun `the language test also holds with an own instruction`() {
        assertEquals(
            Verdict.LANGUAGE,
            verdict("ich habe heute keine zeit für das meeting", "I have no time for the meeting today.", ownInstruction = true),
        )
    }

    @Test
    fun `the caller's language counts when the dictation's words are too few`() {
        // "Ich hab's" alone says nothing; the engine said German.
        assertEquals(Verdict.LANGUAGE, verdict("Ich hab's", "I've got it, you know.", language = "de", ownInstruction = true))
    }

    @Test
    fun `a short English dictation from an engine set to German stays English`() {
        // Too few words to be sure, but they lean English: a German reply is a translation.
        assertEquals(Verdict.LANGUAGE, verdict("Sounds good to me", "Klingt gut für mich, danke.", language = "de"))
        assertEquals(Verdict.OK, verdict("Sounds good to me", "Sounds good to me.", language = "de"))
    }

    @Test
    fun `an English term in a German dictation is no change of language`() {
        assertEquals(
            Verdict.OK,
            verdict("kannst du den pull request bis morgen reviewen das wäre gut", "Kannst du den Pull Request bis morgen reviewen? Das wäre gut."),
        )
    }

    @Test
    fun `the own-word share with an instruction is lower, but there`() {
        val spoken = "hallo ich komme morgen gegen acht vorbei"
        assertEquals(Verdict.OWN_WORDS, verdict(spoken, "Moin, ich schaue morgen gegen acht rein."))
        assertEquals(Verdict.OK, verdict(spoken, "Moin, ich schaue morgen gegen acht rein.", ownInstruction = true))
        assertEquals(Verdict.OWN_WORDS, verdict(spoken, "Servus, schaue gegen acht morgen mal rein, bis dann.", ownInstruction = true))
    }

    @Test
    fun `a preamble the dictation did not have is rejected`() {
        assertEquals(Verdict.PREAMBLE, verdict("ich komme morgen vorbei", "Hier ist der bereinigte Text: Ich komme morgen vorbei."))
        assertEquals(Verdict.PREAMBLE, verdict("i will be there at eight", "Here is the cleaned text: I will be there at eight."))
        assertEquals(Verdict.OK, verdict("Einkaufsliste Tomaten Gurken Käse", "Einkaufsliste:\n- Tomaten\n- Gurken\n- Käse"))
        assertEquals(Verdict.OK, verdict("wir treffen uns um fünfzehn uhr dreißig im café", "Wir treffen uns um 15:30 Uhr im Café."))
    }

    @Test
    fun `a short label the dictation did not have is rejected`() {
        // One or two words and a colon are a label the model put on the text, and the label
        // would be typed into the field in front of the words.
        assertEquals(Verdict.PREAMBLE, verdict("ich komme morgen um drei", "Nachricht: Ich komme morgen um drei."))
        assertEquals(Verdict.PREAMBLE, verdict("i will be there at eight", "Message: I will be there at eight."))
        assertEquals(Verdict.PREAMBLE, verdict("ich komme morgen um drei", "Text: Ich komme morgen um drei."))
        assertEquals(
            Verdict.PREAMBLE,
            verdict("ich komme morgen um drei vorbei und bringe kuchen mit", "Bereinigter Text: Ich komme morgen um drei vorbei und bringe Kuchen mit."),
        )
        // A label the speaker said is theirs; so is one word of it, heard a little differently.
        assertEquals(Verdict.OK, verdict("wichtig ich komme morgen um drei", "Wichtig: Ich komme morgen um drei."))
        assertEquals(Verdict.OK, verdict("Notiz an mich Milch kaufen", "Notiz an mich: Milch kaufen."))
        assertEquals(Verdict.OK, verdict("Termin Zahnarzt am Montag", "Termin Zahnarzt: am Montag."))
    }

    @Test
    fun `lost line breaks are rejected`() {
        assertEquals(Verdict.LINE_BREAKS, verdict("Hallo Anna,\nich komme morgen.", "Hallo Anna, ich komme morgen."))
        assertEquals(Verdict.OK, verdict("Hallo Anna,\nich komme morgen.", "Hallo Anna,\nich komme morgen."))
    }

    @Test
    fun `a question stays a question, and length still counts`() {
        assertEquals(Verdict.QUESTION, verdict("Wie spät ist es?", "Es ist drei Uhr."))
        assertEquals(Verdict.LENGTH, verdict("wir treffen uns um acht beim alten bahnhof gleich neben dem kiosk", "Ja."))
        assertEquals(Verdict.EMPTY, verdict("hallo", " "))
    }

    @Test
    fun `correction markers`() {
        for (text in listOf("um drei nee um vier", "at three no wait at four", "ohne, stopp, mit", "zwei ich meine drei", "I mean four", "drei, nein, vier", "Ich komme. Nein, doch nicht.", "scratch that")) {
            assertTrue(CleanupGuard.hasCorrectionMarker(text), text)
        }
        for (text in listOf("Nein, ich habe keine Zeit.", "No, I don't think so.", "Ich komme morgen.", "Keine Zeit heute.", "Nein danke", "Neinsager gibt es immer", "Ich komme nicht, obwohl ich will", "Actually I don't have 3 tickets", "I can't come, sorry")) {
            assertFalse(CleanupGuard.hasCorrectionMarker(text), text)
        }
    }

    @Test
    fun `whisper's spelling of a spoken stopp is a correction too`() {
        // On the phone (2026-11-06): "um zwei, nee stopp, um vier" came back from Whisper like this,
        // DeepSeek rightly kept only "um 4", and the guard threw the cleanup away.
        val heard = "Lass uns doch heute um 2 an die Stop um 4 Uhr am Bahnhof treffen"
        assertTrue(CleanupGuard.hasCorrectionMarker(heard))
        assertEquals(Verdict.OK, verdict(heard, "Lass uns doch heute um 4 Uhr am Bahnhof treffen."))
    }

    // --- Other languages ------------------------------------------------------------------

    @Test
    fun `a Chinese or Japanese reply that dropped a filler keeps its words`() {
        // A clause without spaces used to be one word: without "嗯" it was none of the dictation's.
        assertEquals(Verdict.OK, verdict("我明天嗯要去北京然后回家", "我明天要去北京，然后回家。", language = "zh"))
        assertEquals(Verdict.OK, verdict("えーと明日は十時に会社に行きます", "明日は十時に会社に行きます。", language = "ja"))
        assertEquals(Verdict.OK, verdict("えーと明日は十時に会社に行きます", "明日は十時に会社に行きます。"))
        assertEquals(Verdict.OK, verdict("ไปกินข้าวกันไหมครับ", "ไปกินข้าวกันไหมครับ"))
        // An answer in the same script is still mostly other words.
        assertEquals(Verdict.OWN_WORDS, verdict("我明天要去北京开会", "北京是中国的首都，有很多名胜古迹。", language = "zh"))
    }

    @Test
    fun `a question mark in any script counts`() {
        assertEquals(Verdict.OK, verdict("你知道商店几点开门吗？", "你知道商店几点开门吗？", language = "zh"))
        assertEquals(Verdict.OK, verdict("你知道商店几点开门吗?", "你知道商店几点开门吗？", language = "zh"))
        assertEquals(Verdict.QUESTION, verdict("你知道商店几点开门吗？", "商店九点开门。", language = "zh"))
        assertEquals(Verdict.OK, verdict("هل تعرف متى يفتح المحل؟", "هل تعرف متى يفتح المحل؟", language = "ar"))
        assertEquals(Verdict.QUESTION, verdict("هل تعرف متى يفتح المحل؟", "هل تعرف متى يفتح المحل.", language = "ar"))
        // Greek asks with ";".
        assertEquals(Verdict.OK, verdict("ξέρεις τι ώρα ανοίγει το μαγαζί;", "Ξέρεις τι ώρα ανοίγει το μαγαζί;", language = "el"))
        assertEquals(Verdict.QUESTION, verdict("ξέρεις τι ώρα ανοίγει το μαγαζί;", "Ξέρεις τι ώρα ανοίγει το μαγαζί.", language = "el"))
        // Spanish opens with ¿ and closes with ?.
        assertEquals(Verdict.OK, verdict("sabes a qué hora abre la tienda?", "¿Sabes a qué hora abre la tienda?", language = "es"))
    }

    @Test
    fun `a translation into another script is caught in any language`() {
        assertEquals(Verdict.LANGUAGE, verdict("автобус уходит в восемь", "The bus leaves at eight.", language = "ru"))
        assertEquals(Verdict.LANGUAGE, verdict("الاجتماع غدا ملغى", "The meeting tomorrow is cancelled.", language = "ar"))
        assertEquals(Verdict.LANGUAGE, verdict("明天下午的会议取消了", "Meeting cancelled.", language = "zh"))
        assertEquals(Verdict.LANGUAGE, verdict("I think we should go there", "Я думаю, нам стоит пойти туда."))
        // A name in another script is no translation.
        assertEquals(Verdict.OK, verdict("ich treffe heute 李明 im büro", "Ich treffe heute 李明 im Büro."))
    }

    @Test
    fun `in other languages a number word may come back in digits, and digits must stay`() {
        assertEquals(Verdict.OK, verdict("nos vemos a las tres en la oficina", "Nos vemos a las 3 en la oficina.", language = "es"))
        assertEquals(Verdict.OK, verdict("on se voit à trois heures", "On se voit à 3 heures.", language = "fr"))
        assertEquals(Verdict.OK, verdict("明天三点开会", "明天3点开会。", language = "zh"))
        // Nobody named the language, and the words lean neither way.
        assertEquals(Verdict.OK, verdict("nos vemos a las tres en la oficina", "Nos vemos a las 3 en la oficina."))
        // A number with no word gone for it is added.
        assertEquals(Verdict.NUMBER_ADDED, verdict("nos vemos en la oficina", "Nos vemos en la oficina 3.", language = "es"))
        // Digits dropped or changed are rejected in any language.
        assertEquals(Verdict.NUMBER_DROPPED, verdict("nos vemos a las 3 en la oficina", "Nos vemos en la oficina.", language = "es"))
        assertEquals(Verdict.NUMBER_DROPPED, verdict("明天3点开会", "明天开会。", language = "zh"))
        // German and English stay strict: the guard reads their number words.
        assertEquals(Verdict.NUMBER_ADDED, verdict("wir treffen uns um drei", "Wir treffen uns um 4.", language = "de"))
    }

    @Test
    fun `a Chinese self-correction may drop the number taken back`() {
        assertEquals(Verdict.OK, verdict("公交车7点走不对8点走", "公交车8点走。", language = "zh"))
        assertEquals(Verdict.OK, verdict("el autobús sale a las 7 no espera a las 8", "El autobús sale a las 8.", language = "es"))
    }
}

/** About five minutes of German as spoken, and the same tidied - for the long path's tests. */
internal object LongDictation {
    private val SENTENCES = listOf(
        "äh also ich wollte dir noch kurz sagen dass wir morgen um neun uhr anfangen" to
            "Also, ich wollte dir noch kurz sagen, dass wir morgen um neun Uhr anfangen.",
        "das ist nicht nicht so einfach weil die lieferung erst am dienstag kommt" to
            "Das ist nicht so einfach, weil die Lieferung erst am Dienstag kommt.",
        "ähm wir haben keine zeit mehr für eine zweite runde also müssen wir das heute klären" to
            "Wir haben keine Zeit mehr für eine zweite Runde, also müssen wir das heute klären.",
        "kannst du bitte die unterlagen von letzter woche noch einmal durchsehen" to
            "Kannst du bitte die Unterlagen von letzter Woche noch einmal durchsehen?",
        "der kunde hat gesagt dass er mit dem entwurf grundsätzlich zufrieden ist aber die farben ändern möchte" to
            "Der Kunde hat gesagt, dass er mit dem Entwurf grundsätzlich zufrieden ist, aber die Farben ändern möchte.",
        "wir treffen uns dann am besten im büro und gehen danach zusammen essen" to
            "Wir treffen uns dann am besten im Büro und gehen danach zusammen essen.",
        "halt mich bitte auf dem laufenden wenn sich bei dir etwas ändert" to
            "Halt mich bitte auf dem Laufenden, wenn sich bei dir etwas ändert.",
    )

    /** Spoken and tidied, sentence after sentence until about [chars] characters. */
    fun german(chars: Int = 5_000): Pair<String, String> {
        val spoken = StringBuilder()
        val tidied = StringBuilder()
        var i = 0
        while (spoken.length < chars) {
            val (raw, clean) = SENTENCES[i % SENTENCES.size]
            if (spoken.isNotEmpty()) {
                spoken.append(' ')
                tidied.append(' ')
            }
            spoken.append(raw)
            tidied.append(clean)
            i++
        }
        return spoken.toString() to tidied.toString()
    }
}
