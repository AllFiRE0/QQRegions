package dev.qqregions.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разбор коротких длительностей: {@code 30s}, {@code 5m}, {@code 2h}, {@code 1d},
 * {@code 1w} и их сочетания ({@code 1h30m}). В config.yml голое число = секунды.
 * В команде единица обязательна (иначе число можно спутать с ником игрока).
 * {@code 0} / пусто = «без ограничения».
 */
public final class Dur {

    private static final Pattern WHOLE = Pattern.compile("^(?:\\d+[smhdw])+$");
    private static final Pattern PART = Pattern.compile("(\\d+)([smhdw])");

    private Dur() {
    }

    /** Похожа ли строка на длительность (для разбора аргументов команды). */
    public static boolean looksLike(String s) {
        return s != null && WHOLE.matcher(s.toLowerCase(Locale.ROOT)).matches();
    }

    /**
     * Длительность в миллисекундах; -1 — строка не является длительностью;
     * 0 — «без ограничения».
     */
    public static long parseMillis(String s) {
        if (s == null) {
            return -1L;
        }
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty()) {
            return 0L;
        }
        try {
            // Голые цифры (в config.yml) = секунды; "0" = без ограничения.
            if (t.chars().allMatch(Character::isDigit)) {
                return Math.multiplyExact(Long.parseLong(t), 1000L);
            }
            if (!WHOLE.matcher(t).matches()) {
                return -1L;
            }
            long total = 0L;
            Matcher m = PART.matcher(t);
            while (m.find()) {
                long n = Long.parseLong(m.group(1));
                long unit;
                switch (m.group(2)) {
                    case "s":
                        unit = 1_000L;
                        break;
                    case "m":
                        unit = 60_000L;
                        break;
                    case "h":
                        unit = 3_600_000L;
                        break;
                    case "d":
                        unit = 86_400_000L;
                        break;
                    default:
                        unit = 604_800_000L;
                        break;
                }
                total = Math.addExact(total, Math.multiplyExact(n, unit));
            }
            return total;
        } catch (ArithmeticException | NumberFormatException e) {
            return -1L;
        }
    }
}
