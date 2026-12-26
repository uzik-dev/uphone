package dev.vlads.uphone.ui;

/**
 * The starting list of the streamer mode: our own, not an official list of any platform (Twitch publishes none). Only
 * what Twitch's rules ban a channel for, in Russian and English: hateful slurs and telling someone to kill themselves.
 * Swearing is allowed there, so it is not here; in lower case, {@code ё} written as {@code е}.
 *
 * <p>How an entry is matched by {@link CensorMatcher}: {@code =word} the whole word only; {@code stem} a word that
 * begins so; {@code +stem} the same, also behind a Russian prefix (на-, по-, за-, ...); {@code *part} anywhere in a
 * word. Short stems that innocent words begin with are whole words here.
 */
final class CensorWords {
    static final String[] BANNED = {
            // Russian slurs: orientation
            "*пидор", "*пидар", "*пидрил", "=педик", "=педики", "=педика",
            // Russian slurs: disability
            "=даун", "=дауны",
            // Russian slurs: race and nationality
            "=жид", "=жиды", "=жида", "=жидов", "жидяр", "=хач", "=хачи", "=хачей", "=чурка", "=чурки", "=чурок",
            "черномаз", "*черножоп", "нигер", "нигга", "=хохол", "=хохлы", "=хохлов", "хохляц", "кацап",
            // English slurs
            "*nigger", "*nigga", "=niga", "=nigas", "*faggot", "=fag", "=fags", "retard", "=dyke", "=dykes", "=kike", "=kikes",
            "=spic", "=spics", "=chink", "=chinks", "=gook", "=gooks", "=coon", "=coons", "=paki", "=pakis",
            "=tranny", "=trannies",
            // telling someone to kill themselves
            "=kys",
            // Russian slurs typed in Latin letters
            "*pidor", "*pidar",
    };

    /** Innocent words that begin like a banned one: a match they cover is left alone. */
    static final String[] ALLOWED = {
            "retardant", "нигери", "нигерс", "snigger",
    };

    /** What may stand before a {@code +stem}. */
    static final String[] PREFIXES = {
            "на", "по", "за", "вы", "у", "от", "ото", "отъ", "пере", "про", "об", "объ", "обо", "раз", "рас", "разъ", "до",
            "с", "съ", "взъ", "въ", "при", "под", "подъ", "из", "ис", "изъ", "а", "о", "ни", "не", "недо", "пре",
    };

    private CensorWords() {
    }
}
