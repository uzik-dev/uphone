package dev.vlads.uphone.ui;

/**
 * The starting list of the streamer mode: our own, not an official list of any platform. Slurs and strong profanity
 * in Russian and English that a streamer could be punished for, in lower case, {@code ё} written as {@code е}.
 *
 * <p>How an entry is matched by {@link CensorMatcher}: {@code =word} the whole word only; {@code stem} a word that
 * begins so; {@code +stem} the same, also behind a Russian prefix (на-, по-, за-, ...); {@code *part} anywhere in a
 * word. Short stems that innocent words begin with are whole words here.
 */
final class CensorWords {
    static final String[] BANNED = {
            // Russian: profanity
            "+хуй", "+хуя", "+хуе", "+хуи", "+хую", "*пизд", "пзд", "=хй", "блдь", "=хули", "=хуле",
            "*бляд", "блят", "=бля", "=блеать",
            "+ебат", "+ебал", "+ебаш", "+ебан", "+ебуч", "+ебну", "+ебл", "+ебис", "+ебен", "+ебет", "+ебеш", "+ебок",
            "+ебищ", "+ебк", "=ебу", "=выебу", "=заебу", "=наебу", "=поебу", "=разъебу", "=ебут", "=съебу", "=объеб", "=заеб", "=наеб", "=поеб", "=уеб", "=уебу",
            "*долбоеб", "*долбаеб",
            "=хер", "=хера", "=херу", "=хером", "+херн", "+херов", "+херач", "=херово", "=нахер", "=похер", "=нихера",
            "=охереть", "=охерен", "=охеренно",
            "+мудак", "мудач", "мудил", "мудозв", "+залуп", "+дроч", "*гандон", "*гондон", "говн", "ублюд",
            "=сука", "=суки", "=суке", "=суку", "=сукой", "=суками", "=сукин", "сучар", "=сучка", "=сучки", "=сучий",
            "шлюх", "шалав", "=курва", "=курвы", "+трахат", "+трахал", "+трахну",
            "=манда", "=манду", "=манды", "=мандой", "мандавош", "=чмо", "чмошн",
            // Russian: slurs
            "*пидор", "*пидар", "*пидрил", "=педик", "=педики", "=педика", "=даун", "=дауны",
            "=жид", "=жиды", "=жида", "=жидов", "жидяр", "=хач", "=хачи", "=хачей", "=чурка", "=чурки", "=чурок",
            "черномаз", "*черножоп", "нигер", "нигга", "=хохол", "=хохлы", "=хохлов", "хохляц", "кацап",
            // English: profanity
            "*fuck", "*motherf", "=fuk", "=fuking", "=fukin", "=fock", "=focking", "fvck", "phuck", "fck", "=stfu",
            "shit", "bullshit", "horseshit", "dipshit", "bitch", "=biatch", "cunt",
            "=ass", "=asses", "=arse", "*asshole", "*arsehole", "dumbass", "jackass",
            "=dick", "=dicks", "dickhead", "=cock", "=cocks", "cocksuck", "pussy", "whore", "slut",
            "=twat", "=wank", "=wanker", "=wankers", "=wanking", "bastard", "=cum", "cumshot", "jizz",
            "blowjob", "handjob", "dildo", "=penis", "=tits", "=kys",
            // English: slurs and abuse
            "*nigger", "*nigga", "=niga", "=nigas", "*faggot", "=fag", "=fags", "retard", "=dyke", "=dykes", "=kike", "=kikes",
            "=spic", "=spics", "=chink", "=chinks", "=gook", "=gooks", "=coon", "=coons", "=paki", "=pakis",
            "=tranny", "=trannies", "=rape", "=raped", "=rapes", "=raping", "rapist",
            // Russian swearing typed in Latin letters
            "blyat", "blyad", "=blya", "=suka", "=suki", "*pidor", "*pidar", "*pizd", "nahui", "nahuy", "naxui",
            "naxuy", "huynya", "=huy", "=xuy", "=xui", "ebat", "=ebal", "zaebal", "mudak", "gandon", "*dolboeb",
    };

    /** Innocent words that begin like a banned one: a match they cover is left alone. */
    static final String[] ALLOWED = {
            "assess", "shiitake", "shitake", "retardant", "pussycat", "slutsk", "нигери", "нигерс", "трахе", "трахом", "snigger",
    };

    /** What may stand before a {@code +stem}. */
    static final String[] PREFIXES = {
            "на", "по", "за", "вы", "у", "от", "ото", "отъ", "пере", "про", "об", "объ", "обо", "раз", "рас", "разъ", "до",
            "с", "съ", "взъ", "въ", "при", "под", "подъ", "из", "ис", "изъ", "а", "о", "ни", "не", "недо", "пре",
    };

    private CensorWords() {
    }
}
