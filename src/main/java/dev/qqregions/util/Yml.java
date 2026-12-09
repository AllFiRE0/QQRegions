package dev.qqregions.util;

import dev.qqregions.QQRegions;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Утилиты конфигов: автоматическое обновление файлов плагина (config.yml,
 * lang.yml, меню и т.п.) через ключ {@code config-version}. При смене версии
 * файла в jar дефолтный файл копируется заново (старая версия сохраняется
 * рядом как {@code <имя>.old}), либо недостающие ключи дополняются в памяти.
 */
public final class Yml {

    public static final String VERSION_KEY = "config-version";

    private Yml() {
    }

    /** Загрузить ресурс из jar как YamlConfiguration (null, если нет/битый). */
    public static YamlConfiguration jar(QQRegions plugin, String path) {
        try (InputStream in = plugin.getResource(path)) {
            if (in == null) {
                return null;
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            plugin.getLogger().warning("Не удалось прочитать ресурс " + path + ": " + t.getMessage());
            return null;
        }
    }

    /** Версия конфига ({@code config-version}; отсутствует/битая = 0). */
    public static int version(FileConfiguration cfg) {
        if (cfg == null || !cfg.contains(VERSION_KEY)) {
            return 0;
        }
        Object v = cfg.get(VERSION_KEY);
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Авто-обновление файла из jar: если версия файла ниже версии ресурса —
     * дефолт копируется заново (старый файл — бэкап {@code <имя>.old}),
     * новые значения подхватываются при следующей перезагрузке.
     */
    public static void upgrade(QQRegions plugin, String resource, File file) {
        if (!file.exists()) {
            plugin.saveResource(resource, false);
            return;
        }
        dedupeFile(plugin.getLogger(), file);
        YamlConfiguration jar = jar(plugin, resource);
        if (jar == null) {
            return;
        }
        int jv = version(jar);
        int dv;
        try {
            dv = version(YamlConfiguration.loadConfiguration(file));
        } catch (Exception e) {
            // Битый YAML на диске (например после ручной правки): не даём
            // плагину упасть при старте — считаем версию 0 и перезаписываем
            // файл из jar (бэкап битой копии остаётся рядом).
            plugin.getLogger().warning("Повреждённый " + resource
                    + " на диске — будет восстановлен из jar: " + e.getMessage());
            dv = 0;
        }
        if (jv <= dv) {
            return;
        }
        try {
            File bak = new File(file.getParentFile(), file.getName() + ".old");
            Files.copy(file.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось создать бэкап " + file.getName() + ": " + e.getMessage());
        }
        try {
            plugin.saveResource(resource, true);
            plugin.getLogger().info("Конфиг " + resource + " обновлён с версии " + dv + " до " + jv
                    + " (старая копия: " + file.getName() + ".old)");
        } catch (Throwable t) {
            plugin.getLogger().warning("Не удалось обновить " + resource + ": " + t.getMessage());
        }
    }

    /** Дописать в cfg недостающие ключи из дефолтов jar (существующие значения
     *  игрока не трогаются — подходят для ручных переводов/цен).
     *
     *  @param keepIfPresent секции, содержимое которых НЕ дополняется из дефолта,
     *                       если сама секция уже есть в файле игрока. Нужно для
     *                       товаров магазина: иначе удалённый из shop.yml товар
     *                       «возвращается» из jar при каждой загрузке. */
    public static void mergeDefaults(FileConfiguration cfg, YamlConfiguration defs,
                                     String... keepIfPresent) {
        if (cfg == null || defs == null) {
            return;
        }
        for (String key : defs.getKeys(true)) {
            if (cfg.contains(key, true) || insideKeptSection(cfg, key, keepIfPresent)) {
                continue;
            }
            cfg.set(key, defs.get(key));
        }
    }

    /** true, если key лежит внутри существующей в cfg секции из keepIfPresent. */
    private static boolean insideKeptSection(FileConfiguration cfg, String key,
                                             String... keepIfPresent) {
        if (keepIfPresent == null) {
            return false;
        }
        for (String section : keepIfPresent) {
            if (section != null && !section.isEmpty()
                    && (key.equals(section) || key.startsWith(section + "."))
                    && cfg.contains(section, true)) {
                return true;
            }
        }
        return false;
    }

    // ---------- сохранение с переносом комментариев ----------

    private static final Pattern KEY_LINE =
            // Ключ в кавычках тоже (в меню это "owner", "member", ...).
            Pattern.compile("^(\\s*)\"?([A-Za-z0-9_.\\-]+)\"?\\s*:.*$");

    /** Сохранить конфиг, перенеся комментарии из старой версии файла на те же
     *  ключи (новые ключи пишутся без комментариев). Нужен там, где файл может
     *  переписываться (добавление новых ключей при обновлении) — чтобы не
     *  сбрасывать комментарии разработчика сервера. */
    public static void savePreserving(File file, FileConfiguration cfg) throws IOException {
        String nv = cfg.saveToString();
        if (!file.exists()) {
            Files.write(file.toPath(), nv.getBytes(StandardCharsets.UTF_8));
            return;
        }
        String old = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        Files.write(file.toPath(), preserveComments(old, nv).getBytes(StandardCharsets.UTF_8));
    }

    /** Ключ строки (маппинг) из дампа: только строки вида " indent key:".
     *  Списки ("- ...") и прочее игнорируются — их строки проходят как есть. */
    /** Ключ строки (мэппинг) из дампа: только строки вида " indent key:".
     *  Списки ("- ...") и прочее игнорируются — их строки проходят как есть.
     *  ВАЖНО: перед разбором убирается хвостовой CR (файлы в Windows с CRLF) —
     *  иначе строка "key: value\r" НЕ матчится по regex (точка не ест \r),
     *  ключ не распознаётся, комментарии приклеиваются к чужим ключам ->
     *  при каждом обновлении плагина комментарии дублируются в конфиге. */
    private static boolean parseKeyLine(String line, List<String> keys, List<Integer> inds) {
        if (line == null) {
            return false;
        }
        int end = line.length();
        while (end > 0 && (line.charAt(end - 1) == '\r' || line.charAt(end - 1) == '\n')) {
            end--;
        }
        String raw = end == line.length() ? line : line.substring(0, end);
        Matcher m = KEY_LINE.matcher(raw);
        if (!m.matches()) {
            return false;
        }
        int indent = m.group(1).length();
        while (!inds.isEmpty() && inds.get(inds.size() - 1) >= indent) {
            inds.remove(inds.size() - 1);
            keys.remove(keys.size() - 1);
        }
        String key = m.group(2);
        keys.add(key);
        inds.add(indent);
        return true;
    }

    /** Индекс начала инлайнового комментария " #..." ВНЕ кавычек (позиция
     *  пробела перед '#'); -1, если комментария нет. Работает и со значением
     *  типа "" или 'text' — маркеры кавычек отслеживаются, '#' внутри кавычек
     *  (например &#000000 в строке) комментарием не считается. */
    private static int inlineIndex(String raw) {
        boolean inS = false, inD = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\'' && !inD) {
                inS = !inS;
            } else if (c == '"' && !inS) {
                inD = !inD;
            } else if (c == '#' && !inS && !inD && i > 0 && raw.charAt(i - 1) == ' ') {
                return i - 1;
            }
        }
        return -1;
    }

    /**
     * Продолжение многострочного значения? (строка внутри незакрытой кавычки).
     * Такие строки начинаются с «#» (например «#59806f{region}&7.'») и НЕ
     * являются комментариями - иначе сборка мусора ломает YAML.
     */
    private static boolean insideString(String line, boolean[] inS, boolean[] inD) {
        boolean wasInside = inS[0] || inD[0];
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\'' && !inD[0]) {
                inS[0] = !inS[0];
            } else if (c == '"' && !inS[0]) {
                inD[0] = !inD[0];
            }
        }
        return wasInside;
    }

    /** Инлайновые комментарии старых ключей (дот-путь -> " #..." без ведущей
     *  части строки). Для пустых значений вида `key: "" #"пояснение"` — чтобы
     *  при перезаписи пояснение не терялось, а значение оставалось пустым. */
    private static Map<String, String> collectInline(String old) {
        Map<String, String> out = new HashMap<>();
        List<String> keys = new ArrayList<>();
        List<Integer> inds = new ArrayList<>();
        boolean[] inS = {false};
        boolean[] inD = {false};
        for (String line : old.split("\n", -1)) {
            boolean inside = insideString(line, inS, inD);
            String t = line.trim();
            if (inside || t.startsWith("#") || t.startsWith("-")) {
                continue;
            }
            if (!parseKeyLine(line, keys, inds)) {
                continue;
            }
            int idx = inlineIndex(line);
            if (idx >= 0) {
                String tail = line.substring(idx);
                if (!tail.isEmpty()) {
                    out.putIfAbsent(pathOf(keys), tail);
                }
            }
        }
        return out;
    }

    /** Дот-путь строго текущего ключа (keys уже содержит его):
     *  например ["select", "interactive-help"] -> "select.interactive-help". */
    private static String pathOf(List<String> keys) {
        if (keys.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) {
                sb.append('.');
            }
            sb.append(keys.get(i));
        }
        return sb.toString();
    }

    /** Старые комментарии по ключам: ключ -> строки-комментарии (как в файле,
     *  с оригинальными отступами), стоящие НЕПОСРЕДСТВЕННО над этим ключом. */
    private static Map<String, List<String>> collectComments(String old) {
        Map<String, List<String>> out = new HashMap<>();
        List<String> keys = new ArrayList<>();
        List<Integer> inds = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        boolean[] inS = {false};
        boolean[] inD = {false};
        for (String line : old.split("\n", -1)) {
            boolean inside = insideString(line, inS, inD);
            String t = line.trim();
            if (!inside && t.startsWith("#")) {
                pending.add(line);
                continue;
            }
            if (inside || t.startsWith("-")) {
                continue;
            }
            if (!parseKeyLine(line, keys, inds)) {
                continue;
            }
            if (!pending.isEmpty()) {
                String path = pathOf(keys);
                out.putIfAbsent(path, new ArrayList<>());
                out.get(path).addAll(collapseRepeats(pending));
            }
            pending.clear();
        }
        if (!pending.isEmpty()) {
            // Комментарии в самом конце файла (после последнего ключа).
            out.put(EOF_KEY, new ArrayList<>(collapseRepeats(pending)));
        }
        return out;
    }

    /** Служебный ключ для комментариев после последнего ключа файла. */
    private static final String EOF_KEY = "\u0000eof";

    /**
     * Схлопывает серию комментариев, состоящую из N одинаковых повторов блока
     * (A A A -> A, повтор может быть и неполным в конце). Сравнение без учёта
     * отступов и \r. Серию без периода возвращает как есть.
     */
    private static List<String> collapseRepeats(List<String> run) {
        int n = run.size();
        for (int p = 1; p <= n / 2; p++) {
            boolean ok = true;
            for (int k = p; k < n; k++) {
                if (!run.get(k).trim().equals(run.get(k % p).trim())) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                return new ArrayList<>(run.subList(0, p));
            }
        }
        return run;
    }

    /**
     * Как {@link #collapseRepeats}, но серия может содержать ПУСТЫЕ строки:
     * шапка файла, продублированная через пустую строку
     * («шапка, пусто, шапка, пусто»), схлопывается в одну. Повторяющийся блок
     * обязан содержать хотя бы одну строку-комментарий, поэтому обычные
     * несколько пустых строк подряд не трогаются.
     *
     * <p>ВАЖНО: период ищется по строкам БЕЗ пустых (одна случайно не на своём
     * месте пустая строка — например, дубль №2 вставлен без разделителя, а
     * дубль №1 отделён пустой строкой от исходника — раньше ломала поиск
     * периода целиком, и 16-кратный дубль шапки lang.yml вообще не схлопывался).
     * Отступ пустых строк по краям серии (до первого и после последнего
     * комментария) сохраняется, остальные — часть мусора и выбрасываются.
     */
    private static List<String> collapseRepeatsWithBlanks(List<String> run) {
        List<String> core = new ArrayList<>();
        for (String l : run) {
            if (!l.trim().isEmpty()) {
                core.add(l);
            }
        }
        if (core.isEmpty()) {
            return run;
        }
        int n = core.size();
        for (int p = 1; p <= n / 2; p++) {
            if (n % p != 0) {
                continue;
            }
            boolean hasComment = false;
            for (int i = 0; i < p; i++) {
                if (core.get(i).trim().startsWith("#")) {
                    hasComment = true;
                    break;
                }
            }
            if (!hasComment) {
                continue;
            }
            boolean ok = true;
            for (int k = p; k < n; k++) {
                if (!core.get(k).trim().equals(core.get(k % p).trim())) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                List<String> out = new ArrayList<>();
                if (run.get(0).trim().isEmpty()) {
                    out.add("");
                }
                out.addAll(core.subList(0, p));
                if (run.get(run.size() - 1).trim().isEmpty() && run.size() > 1) {
                    out.add("");
                }
                return out;
            }
        }
        return run;
    }

    /**
     * Строка-«эхо»: комментарий, чей текст (без ведущих «#»/пробела) буквально
     * совпадает с хвостом одной из недавних НЕкомментарийных строк файла —
     * это случайно продублированный кусок многострочного YAML-значения
     * (например {@code '#59806f{region}&7.'} — перенос строки внутри кавычек
     * сам по себе начинается с «#», раз в значении встречается hex-цвет), а не
     * настоящий документирующий комментарий. В отличие от обычных дублей,
     * такая строка не нужна НИ В ОДНОЙ копии — удаляется целиком.
     */
    private static boolean isEchoOfRecentContent(String line, List<String> recentContent) {
        String t = line.trim();
        if (!t.startsWith("#") || recentContent.isEmpty()) {
            return false;
        }
        String norm = t.substring(1).trim();
        if (norm.isEmpty()) {
            return false;
        }
        return recentContent.contains(norm);
    }

    /** Нормализованная форма «хвоста» реальной (некомментарийной) строки для
     *  сравнения с {@link #isEchoOfRecentContent}: без ведущих пробелов и,
     *  если строка сама начинается с «#» (перенос значения с hex-цветом или
     *  похожим), без этой решётки тоже — чтобы сравнение было симметричным. */
    private static String normalizeContentLine(String line) {
        String t = line.trim();
        if (t.startsWith("#")) {
            t = t.substring(1).trim();
        }
        return t;
    }

    /**
     * Убирает комментарии из дампа Bukkit. На Paper 1.18+ YamlConfiguration
     * сам хранит и пишет комментарии (parseComments), поэтому дамп, к которому
     * мы потом ещё раз добавляем комментарии из старого файла, содержал каждый
     * комментарий дважды при каждом сохранении. Пустые строки и инлайновые
     * комментарии остаются; строки внутри многострочных значений в кавычках
     * (они тоже могут начинаться с «#») не трогаем.
     */
    private static String stripNativeComments(String nv) {
        StringBuilder sb = new StringBuilder(nv.length());
        boolean[] inS = {false};
        boolean[] inD = {false};
        String[] lines = nv.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            boolean inside = insideString(line, inS, inD);
            if (!inside && line.trim().startsWith("#")) {
                continue;
            }
            sb.append(line);
            if (i < lines.length - 1) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * Разовая чистка файла от уже накопленных дублей комментариев: подряд идущие
     * одинаковые блоки (A A A -> A) схлопываются, а строки-«эхо» хвоста
     * многострочных значений (см. {@link #isEchoOfRecentContent}) удаляются
     * полностью. Вызывается при старте/релоаде до чтения файла; если
     * что-то поменялось - рядом остаётся копия {@code <имя>.comments.bak}.
     * Значения и ключи не затрагиваются — только комментарии.
     */
    public static void dedupeFile(java.util.logging.Logger log, File file) {
        try {
            if (file == null || !file.isFile()) {
                return;
            }
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            String[] lines = text.split("\n", -1);
            List<String> out = new ArrayList<>(lines.length);
            boolean[] inS = {false};
            boolean[] inD = {false};
            List<String> run = new ArrayList<>();
            // Последние несколько «реальных» (не-комментарийных) физических
            // строк — в т.ч. строки-продолжения многострочных значений в
            // кавычках (они тоже МОГУТ начинаться с «#», например hex-цвет
            // '#59806f{region}&7.' на новой строке): сравниваем с ними, чтобы
            // отличить настоящий комментарий от случайно задублированного
            // хвоста такого значения.
            List<String> recentContent = new ArrayList<>();
            boolean changed = false;
            boolean echoRemoved = false;
            for (String line : lines) {
                boolean inside = insideString(line, inS, inD);
                boolean comment = !inside && line.trim().startsWith("#");
                boolean blank = !inside && line.trim().isEmpty();
                if (comment && isEchoOfRecentContent(line, recentContent)) {
                    echoRemoved = true;
                    continue; // мусор — не нужна ни одна копия
                }
                if (comment || (blank && !run.isEmpty())) {
                    run.add(line);   // пустые строки внутри серии комментариев — часть серии
                    continue;
                }
                if (!run.isEmpty()) {
                    List<String> c = collapseRepeatsWithBlanks(run);
                    changed |= c.size() != run.size();
                    out.addAll(c);
                    run.clear();
                }
                out.add(line);
                if (!line.trim().isEmpty()) {
                    recentContent.add(normalizeContentLine(line));
                    if (recentContent.size() > 6) {
                        recentContent.remove(0);
                    }
                }
            }
            if (!run.isEmpty()) {
                List<String> c = collapseRepeatsWithBlanks(run);
                changed |= c.size() != run.size();
                out.addAll(c);
            }
            changed |= echoRemoved;
            if (!changed) {
                return;
            }
            File bak = new File(file.getParentFile(), file.getName() + ".comments.bak");
            Files.copy(file.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.write(file.toPath(), String.join("\n", out).getBytes(StandardCharsets.UTF_8));
            if (log != null) {
                log.info(file.getName() + ": убраны дубли комментариев (копия: " + bak.getName() + ")");
            }
        } catch (Throwable e) {
            if (log != null) {
                log.warning("Не удалось почистить комментарии в " + file.getName() + ": " + e.getMessage());
            }
        }
    }

    /**
     * Убирает повторяющиеся одинаковые БЛОКИ комментариев.
     * Баг старых версий оставлял в конфиге копии целого блока комментариев
     * (например 4 одинаковых блока подряд) - здесь схлопываем в один.
     */
    private static List<String> dedupeCommentBlocks(List<String> comments) {
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < comments.size()) {
            int j = i;
            while (j < comments.size() && comments.get(j).trim().startsWith("#")) {
                j++;
            }
            int n = j - i;
            boolean dup = out.size() >= n;
            if (dup) {
                for (int k = 0; k < n; k++) {
                    String a = out.get(out.size() - n + k).trim();
                    String b = comments.get(i + k).trim();
                    if (!a.equals(b)) {
                        dup = false;
                        break;
                    }
                }
            }
            if (!dup) {
                out.addAll(comments.subList(i, j));
            }
            i = j;
        }
        return out;
    }

    /** Блок комментариев (список строк) или null, если это не комментарии. */
    private static List<String> asBlock(List<String> lines, int from) {
        int j = from;
        while (j < lines.size() && lines.get(j).trim().startsWith("#")) {
            j++;
        }
        return j > from ? lines.subList(from, j) : null;
    }

    /**
     * То же, что {@link #savePreserving(File, FileConfiguration)}, но ключам без
     * комментариев в файле подставляются комментарии из дефолтного файла jar
     * (так новые разделы, например gps, появляются сразу с пояснениями).
     */
    public static void savePreserving(File file, FileConfiguration cfg, String jarText) throws IOException {
        String nv = cfg.saveToString();
        if (!file.exists()) {
            Files.write(file.toPath(), nv.getBytes(StandardCharsets.UTF_8));
            return;
        }
        String old = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        Files.write(file.toPath(), preserveComments(old, nv, jarText).getBytes(StandardCharsets.UTF_8));
    }

    /** Перекинуть сохранённые комментарии в новый дамп по совпадающим ключам. */
    private static String preserveComments(String old, String nv) {
        return preserveComments(old, nv, null);
    }

    private static String preserveComments(String old, String nv, String jarText) {
        Map<String, List<String>> comments = collectComments(old);
        Map<String, String> jarInline = null;
        if (jarText != null) {
            Map<String, List<String>> jc = collectComments(jarText);
            jc.remove(EOF_KEY);
            for (Map.Entry<String, List<String>> e : jc.entrySet()) {
                comments.putIfAbsent(e.getKey(), e.getValue());
            }
            jarInline = collectInline(jarText);
        }
        // Дамп Bukkit уже содержит комментарии (parseComments) - убираем их,
        // иначе ниже они добавятся второй раз (причина дублей в конфигах).
        nv = stripNativeComments(nv);
        Map<String, String> inline = collectInline(old);
        if (jarInline != null) {
            for (Map.Entry<String, String> e : jarInline.entrySet()) {
                inline.putIfAbsent(e.getKey(), e.getValue());
            }
        }
        if (comments.isEmpty() && inline.isEmpty()) {
            return nv;
        }
        Set<String> placed = new HashSet<>();
        StringBuilder out = new StringBuilder(nv.length() + 512);
        List<String> keys = new ArrayList<>();
        List<Integer> inds = new ArrayList<>();
        // Последний выведенный блок комментариев: одинаковый блок подряд (в
        // пределах одной секции) выводим только один раз - это чинит спам
        // копий, который оставляли старые версии.
        List<String> lastBlock = null;
        int lastIndent = -1;
        for (String line : nv.split("\n")) {
            String t = line.trim();
            if (t.startsWith("-") || !parseKeyLine(line, keys, inds)) {
                out.append(line).append('\n');
                continue;
            }
            String path = pathOf(keys);
            int indent = inds.isEmpty() ? 0 : inds.get(inds.size() - 1);
            if (lastBlock != null && indent < lastIndent) {
                lastBlock = null;      // вышли из секции
            }
            if (!placed.contains(path)) {
                placed.add(path);
                List<String> cs = comments.get(path);
                if (cs != null) {
                    int i = 0;
                    while (i < cs.size()) {
                        List<String> block = asBlock(cs, i);
                        if (block == null) {
                            i++;
                            continue;
                        }
                        boolean dup = lastBlock != null && lastIndent == indent
                                && lastBlock.size() == block.size();
                        if (dup) {
                            for (int k = 0; k < block.size(); k++) {
                                if (!lastBlock.get(k).trim().equals(block.get(k).trim())) {
                                    dup = false;
                                    break;
                                }
                            }
                        }
                        if (!dup) {
                            for (String c : block) {
                                out.append(c).append('\n');
                            }
                            lastBlock = new ArrayList<>(block);
                            lastIndent = indent;
                        }
                        i += block.size();
                    }
                }
            }
            String tail = inline.get(path);
            if (tail != null && line.indexOf('#') < 0) {
                out.append(line).append(tail).append('\n');
            } else {
                out.append(line).append('\n');
            }
        }
        List<String> eof = comments.get(EOF_KEY);
        if (eof != null) {
            String s = out.toString();
            if (!s.endsWith("\n")) {
                out.append('\n');
            }
            for (String c : eof) {
                out.append(c).append('\n');
            }
        }
        return out.toString();
    }
}