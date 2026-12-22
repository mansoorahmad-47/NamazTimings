package io.frontierlabs.namaz.core

import java.text.Normalizer

data class Topic(val title: String, val urdu: String, val book: String, val number: String,
                 val keywords: String, val dua: Boolean = false)

// These are an index of topics, never generated answers. Numbers refer to
// the particular edition included in the app, especially for Sahih Muslim.
object Deen {
    val topics = listOf(
        Topic("Smiling and charity", "مسکراہٹ اور صدقہ", "tirmidhi", "1956", "smile smiling muskurana muskurahat muskurana sadqa charity مسکرانا مسکرانے مسکراہٹ صدقہ"),
        Topic("Before sleep", "سونے سے پہلے", "bukhari", "247", "sleep bed sone sonay sona pehle neend سونے نیند وضو", true),
        Topic("Waking up", "جاگنے کی دعا", "bukhari", "6324", "wake waking sleep morning uthna subah jagna اٹھنے جاگنے صبح", true),
        Topic("Night recitation", "رات کی تلاوت", "bukhari", "5017", "sleep recite sone tilawat raat رات تلاوت سوتے"),
        Topic("Cleaning the teeth", "مسواک", "bukhari", "887", "miswak siwak teeth مسواک"),
        Topic("Wudu", "وضو کا طریقہ", "bukhari", "159", "wudu wudhu wuzu wazu ablution وضو"),
        Topic("Entering and leaving the mosque", "مسجد میں داخل ہونا اور نکلنا", "muslim", "1652", "mosque masjid dakhil مسجد داخل", true),
        Topic("Responding to the adhan", "اذان کا جواب", "bukhari", "611", "azan adhan jawab اذان جواب"),
        Topic("Prayer", "نماز", "bukhari", "631", "prayer pray salah namaz salat نماز"),
        Topic("Friday preparations", "جمعہ کی تیاری", "bukhari", "883", "friday jumma jummah juma ghusl جمعہ غسل"),
        Topic("Eating with the right hand", "دائیں ہاتھ سے کھانا", "bukhari", "5376", "food meal eating khana hand کھانا ہاتھ"),
        Topic("Drinking while standing · warning", "کھڑے ہو کر پینے سے ممانعت", "muslim", "5277", "drink standing water kharay khare pani peena کھڑے پانی پینا"),
        Topic("Drinking while standing · report of Ali", "کھڑے ہو کر پینا، روایتِ علی", "bukhari", "5615", "drink standing water kharay khare pani peena کھڑے پانی پینا"),
        Topic("Drinking Zamzam", "زمزم پینا", "bukhari", "5617", "zamzam زمزم کھڑے standing kharay"),
        Topic("Drinking water", "پانی پینا", "bukhari", "153", "drink water pani peena پینا پانی"),
        Topic("Pre-dawn meal", "سحری", "bukhari", "1923", "fast sehri suhoor roza سحری روزہ"),
        Topic("Travel", "سفر کی دعا", "muslim", "3275", "travel journey safar سفر", true),
        Topic("Greeting others", "سلام کرنا", "bukhari", "6231", "greet salam salaam سلام"),
        Topic("Neighbours and guests", "پڑوسی اور مہمان", "bukhari", "6018", "neighbour neighbor guest mehman padosi پڑوسی مہمان"),
        Topic("Mercy to children", "بچوں پر شفقت", "bukhari", "5997", "mercy kindness children bachay بچے رحم شفقت"),
        Topic("Managing anger", "غصے پر قابو", "bukhari", "6116", "anger angry ghussa gussa غصہ غصے"),
        Topic("Asking for guidance", "استخارہ", "bukhari", "1166", "istikharah istikhara decision استخارہ", true),
        Topic("Worry and grief", "فکر اور غم", "bukhari", "6369", "grief anxiety worry debt pareshani qarz غم پریشانی قرض", true),
        Topic("Remembrance", "ذکر", "bukhari", "6406", "dhikr zikr tasbeeh remembrance ذکر تسبیح", true),
    )

    private val aliases = listOf(
        "smile smiling muskurana muskurahat مسکراہٹ مسکرانا مسکرانے",
        "charity sadqa sadaka sadaqah sadaqa صدقہ صدقه",
        "standing kharay khare khara khada کھڑے کھڑا",
        "drink drinking drank peena pina peene پینا پینے",
        "water pani paani پانی ماء", "debts debt loan lending qarz karz قرض ادھار",
        "interest usury riba sood سود ربا", "prayer prayers pray salah salat namaz نماز صلاة",
        "sleep bed sleeping sona sonay sone نیند سونے", "parents mother father walidain maa baap والدین ماں باپ",
        "mercy forgiveness maghfirat maafi معافی مغفرت", "mosque masjid مسجد", "fast fasting roza roze روزہ روزے",
        "anger angry ghussa gussa غصہ", "intention intentions niyat niyyah نیت",
        "food eating eat khana کھانا", "marriage marry shadi nikah نکاح شادی",
        "friday jummah jumma juma جمعہ", "wudu ablution wuzu wazu وضو",
        "supplication dua duas prayer دعا دعائیں", "patience sabr صبر",
        "greeting salam salaam سلام", "travel journey safar سفر", "ablution wudhu وضو",
        "zakat zakah zakaat زکوۃ زکات", "fasting ramadan ramzan رمضان", "truth sach سچ",
        "backbiting gheebat ghibat غیبت", "lie lying jhoot جھوٹ", "neighbour neighbor parosi padosi پڑوسی",
        "smiling smilling muskurna مسکراہٹ", "anger ghusa غصہ", "fajr fajar فجر",
        "verses ayat ayah آیت", "recite recitation tilawat تلاوت", "pilgrimage hajj حج",
        "hijab pardah purdah پردہ حجاب", "divorce talaq طلاق", "inheritance wirasat وراثت",
    ).map { tokens(it).toSet() }
    private val ignore = tokens("a i is and it the to for what how do does islam say about in on of from that can you are " +
        "maine mene suna sunna hai hain tha bhi ki ke ka ko se aur kya par kar kis mujhe mein me ye yeh batao " +
        "کیا ہے اور میں ہیں کے کو نے سنا کہ پر بھی کی کا سے").toSet()

    fun digits(text: String) = buildString {
        for (c in text) append(c.digitToIntOrNull()?.digitToChar() ?: c)
    }

    fun fold(text: String) = Normalizer.normalize(digits(text).lowercase(), Normalizer.Form.NFKD)
        .replace(Regex("[\\p{M}ـ]"), "").replace('ي','ی').replace('ى','ی').replace('ك','ک')
        .replace('ٱ','ا').replace('ہ','ه')
    private fun tokens(text: String) = fold(text).split(Regex("[^\\p{L}]+")).filter { it.length > 1 }

    fun query(text: String): Map<String, Float> {
        val result = linkedMapOf<String, Float>()
        for (word in tokens(text).filterNot { it in ignore }.distinct().take(10)) {
            result[word] = 1f
            for (group in aliases) if (word in group) group.forEach { result.putIfAbsent(it, .62f) }
        }
        return result
    }

    fun matchingTopics(query: Map<String, Float>) = topics.map { topic ->
        val terms = tokens(topic.keywords + " " + topic.title + " " + topic.urdu).toSet()
        topic to terms.sumOf { (query[it] ?: 0f).toDouble() }
    }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }

    fun oneEdit(a: String, b: String): Boolean {
        if (a.length > b.length) return oneEdit(b, a)
        if (b.length - a.length > 1) return false
        val first = a.indices.firstOrNull { a[it] != b[it] } ?: return true
        return a.substring(first + if (a.length == b.length) 1 else 0) == b.substring(first + 1)
    }

    fun verseRef(text: String): Pair<Int, Int>? {
        val m = Regex("""(\d{1,3})\s*[:：]\s*(\d{1,3})""").matchEntire(digits(text.trim())) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }
}
