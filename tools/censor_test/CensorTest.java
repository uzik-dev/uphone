// Run from the repo root: javac -encoding UTF-8 -d build/censor_test src/main/java/dev/vlads/uphone/ui/CensorWords.java src/main/java/dev/vlads/uphone/ui/CensorMatcher.java tools/censor_test/CensorTest.java && java -cp build/censor_test CensorTest
import dev.vlads.uphone.ui.CensorMatcher;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class CensorTest {
    private static int failed, total;

    private static void same(CensorMatcher m, String in, String want) {
        total++;
        String got = m.censor(in);
        if (!got.equals(want)) {
            failed++;
            System.out.println("FAIL " + in + " -> " + got + "  (wanted " + want + ")");
        }
    }

    private static void hidden(CensorMatcher m, String... texts) {
        for (String s : texts) {
            total++;
            if (m.mask(s) == null) {
                failed++;
                System.out.println("FAIL not hidden: " + s);
            }
        }
    }

    private static void clean(CensorMatcher m, String... texts) {
        for (String s : texts) same(m, s, s);
    }

    public static void main(String[] args) throws Exception {
        CensorMatcher m = new CensorMatcher(true, List.of());
        // exact span, the rest kept
        same(m, "you faggot off", "you ****** off");
        same(m, "ReTaRdEd hm", "******Ed hm");
        same(m, "n i g g e r ok", "*********** ok");
        same(m, "f.a.g.g.o.t", "***********");
        same(m, "f\u200Ba\u200Bg", "*****");
        same(m, "niggeeer", "********");
        same(m, "§cpi§ldor§r ok", "§c**§l***§r ok");
        same(m, "ну ты пидор, да", "ну ты *****, да");
        same(m, "😀 kys 😀", "😀 *** 😀");
        hidden(m, "n1gger", "nigga", "faggot", "retarded", "f4ggot", "ｒｅｔａｒｄ", "BigNiggerBoy", "kys",
                "пидор", "пид0р", "пидорас", "п и д о р", "пиdор", "педик", "нигер", "хохлы", "жид", "даун", "чурка",
                "черножопый", "pidor", "a".repeat(70) + "pidor");

        // swearing is allowed on Twitch and stays
        clean(m, "you fuck off", "shit", "bitch", "asshole", "cunt", "блять", "сука", "хуй", "на хуй", "пиздец",
                "ебать", "мудак", "говно", "blyat", "suka");

        // innocent words and neighbours
        clean(m, "snigger", "sniggering", "Scunthorpe", "class", "classic", "assistant", "assassin", "assess", "bass", "pass", "as is", "grass",
                "cocktail", "peacock", "Dickens", "shiitake", "mishit", "his hit", "this hit", "push it", "wish it",
                "Niger", "Nigeria", "therapist", "grape", "rapeseed", "title", "cucumber", "document", "analysis",
                "pussycat", "spice", "raccoon", "cocoon", "Japan", "shuttle", "what", "twelve", "Essex", "sextant",
                "Kyiv", "Fukushima", "retardant", "Matsushita", "Hitchcock", "as soon as", "is a sin", "a s",
                "let's hit it", "he's hit", "it’s hit", "p.s. hit me", "a 55 level", "а 55 блоков", "level a 5 5", "class A 55",
                "a $5 bill", "costs a $5", "I'm a 55", "shitake", "E.B. White", "хулиган", "a".repeat(200), "x y", "phantom",
                "455", "5.55", "4:55", "$$$", "@Steve", "hi!",
                "класс", "классный", "оскорблять", "оскорбление", "рубля", "рублях", "употреблять", "употребление",
                "злоупотребляет", "истреблять", "углубляться", "ослаблять", "корабля", "дирижабля", "хлеб", "хлебал",
                "подстраховать", "подстрахуй", "застрахуй", "страхуя", "психуй", "мандарин", "мандат", "команда",
                "на хуторе", "на-хуторе", "ни ху ни ха", "потреблять", "небо", "победа", "победил", "учебник",
                "себе", "тебе", "серебро", "гребля", "погреб", "мебель", "мебели", "ребенок", "стебель", "колебаться",
                "теребить", "жеребенок", "скребут", "небеса", "себя", "дебаты", "ребята", "перебил", "перебьет",
                "херувим", "Херсон", "херес", "мудрый", "мудрость", "сукно", "сук дерева", "барсука", "рисунок",
                "сучок", "трахея", "гондола", "педикюр", "жидкий", "жидкость", "Даунтаун", "чмокнуть", "сим-карта",
                "хохотать", "Нигерия", "хуже", "художник", "худой", "схуднуть", "по хорошему", "из-за того",
                "с уважением", "я б не стал", "1488 блоков", "мандраж", "бляха-муха не считается".replace("бляха", "муха"));

        // own words and the built-in list switched off
        CensorMatcher own = new CensorMatcher(false, List.of("Creeper", "бан", "bad word", "  ", "1488"));
        same(own, "a CREEPER, creepers", "a *******, *******s");
        same(own, "c r e e p e r", "*************");
        same(own, "бан! банан", "***! банан");
        same(own, "a bad word here", "a ******** here");
        same(own, "code 1488", "code ****");
        clean(own, "fuck", "bad", "word");

        // none of the mod's own words may be starred
        for (String lang : new String[]{"en_us", "ru_ru"}) {
            Path file = Path.of("src/main/resources/assets/uphone/lang/" + lang + ".json");
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                total++;
                if (m.mask(line) != null) {
                    failed++;
                    System.out.println("FAIL lang " + lang + ": " + line.trim() + " -> " + m.censor(line.trim()));
                }
            }
        }

        long t = System.nanoTime();
        for (int i = 0; i < 2000; i++) {
            m.mask("обычное сообщение номер " + i + " про то, как мы вчера строили дом у реки and then went home");
        }
        System.out.printf("uncached: %.3f ms per message%n", (System.nanoTime() - t) / 2000 / 1e6);
        System.out.println((total - failed) + "/" + total + " passed");
        if (failed > 0) System.exit(1);
    }
}
