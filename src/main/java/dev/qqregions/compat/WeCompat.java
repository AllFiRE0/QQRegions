package dev.qqregions.compat;

import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.world.item.ItemType;
import dev.qqregions.QQRegions;
import dev.qqregions.selection.Selection;
import dev.qqregions.selection.SelectionManager;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Тонкая безопасная обёртка над WorldEdit (работает и с FAWE, потому что
 * FAWE подменяет реализацию, но не API WorldEdit.getInstance()).
 *
 * <p>Все методы никогда не бросают исключений наружу: при любой ошибке
 * (WorldEdit не установлен, API отличается, FAWE-специфика) возвращается
 * «ничего не сделано» + запись в отладочный лог плагина. Благодаря этому
 *QQRegions продолжает работать вообще без WorldEdit.
 */
public final class WeCompat {

    private final QQRegions plugin;
    /** WorldEdit реально доступен (проверяется один раз и лениво). */
    private Boolean available;
    /** Когда последний раз проверяли доступность WorldEdit. */
    private long lastCheck;
    /** Последнее импортированное выделение — чтобы не импортировать то же самое снова. */
    private final Map<UUID, String> lastImported = new HashMap<>();

    public WeCompat(QQRegions plugin) {
        this.plugin = plugin;
    }

    /**
     * WorldEdit установлен и его API отвечает?
     *
     * <p>Успех запоминается навсегда, а вот неудача проверяется заново раз в
     * 5 секунд: FAWE может подняться позже нас (или наоборот временно не
     * ответить), и закешированный на весь сеанс false убил бы интеграцию
     * молча, без единой записи в лог.
     */
    public boolean available() {
        if (Boolean.TRUE.equals(available)) {
            return true;
        }
        long now = System.currentTimeMillis();
        if (available != null && now - lastCheck < 5000L) {
            return false;
        }
        lastCheck = now;
        boolean ok;
        try {
            ok = WorldEdit.getInstance() != null
                    && WorldEdit.getInstance().getSessionManager() != null;
        } catch (Throwable t) {
            ok = false;
            plugin.dbg("WorldEdit недоступен: " + t);
        }
        available = ok;
        return ok;
    }

    /** Сессия игрока в WorldEdit (или null, если WE/FAWE не готовы). */
    public LocalSession session(Player player) {
        if (!available()) {
            return null;
        }
        try {
            return WorldEdit.getInstance().getSessionManager()
                    .get(BukkitAdapter.adapt(player));
        } catch (Throwable t) {
            plugin.dbg("WE session недоступна для " + player.getName() + ": " + t);
            return null;
        }
    }

    // ---------- инструменты (//wand и пр.) ----------

    /**
     * Есть ли в руке игрока инструмент WorldEdit (в т.ч. FAWE)?
     * Пустая рука и AIR никогда не считаются инструментом.
     */
    public boolean isWeTool(Player player, ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return false;
        }
        LocalSession s = session(player);
        if (s == null) {
            return false;
        }
        try {
            ItemType type = itemType(item.getType());
            return type != null && s.getTool(type) != null;
        } catch (Throwable t) {
            plugin.dbg("WE getTool не удался: " + t);
            return false;
        }
    }

    /**
     * Отвязывает инструмент WorldEdit от предмета в руке, чтобы предмет
     * стал обычным ванильным (добыча/установка продолжают работать, но
     * WorldEdit больше не считает этот предмет своим инструментом).
     *
     * @return true — инструмент был и отвязан; false — отвязывать нечего
     *         либо WE не даёт этого сделать.
     */
    public boolean unbindTool(Player player, ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return false;
        }
        LocalSession s = session(player);
        if (s == null) {
            return false;
        }
        try {
            ItemType type = itemType(item.getType());
            if (type == null || s.getTool(type) == null) {
                return false;
            }
            s.setTool(type, null);
            plugin.dbg("WE tool unbound: " + player.getName() + " " + item.getType());
            return true;
        } catch (Throwable t) {
            plugin.dbg("WE setTool(null) не удался: " + t);
            return false;
        }
    }

    /** Материал Bukkit → ItemType WorldEdit (null, если нет соответствия). */
    private ItemType itemType(Material material) {
        try {
            return ItemType.REGISTRY.get(material.getKey().toString());
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------- выделение ----------

    /**
     * Точки выделения WorldEdit (pos1/pos2) В ПОРЯДКЕ, в каком их ставили
     * игрок (топориком //wand или командами //pos1|//pos2). null — выделения
     * нет, оно не кубоидное или WE недоступно.
     *
     * <p>Важно: {@code CuboidRegion.getPos1()/getPos2()} возвращают ИСХОДНЫЕ
     * точки (не min/max), поэтому «первый клик» админа становится первой
     * точкой выделения QQRegions — так же, как при /rg select pos1|pos2.
     */
    public BlockVector3[] points(Player player) {
        LocalSession s = session(player);
        if (s == null) {
            return null;
        }
        try {
            com.sk89q.worldedit.world.World weWorld =
                    BukkitAdapter.adapt(player.getWorld());
            Region region = s.getSelection(weWorld);
            if (!(region instanceof CuboidRegion box)) {
                return null;
            }
            BlockVector3 p1 = box.getPos1();
            BlockVector3 p2 = box.getPos2();
            if (p1 == null || p2 == null) {
                return null;
            }
            return new BlockVector3[]{p1, p2};
        } catch (Throwable t) {
            // IncompleteRegionException и прочее — просто «выделения нет».
            return null;
        }
    }

    /**
     * Текущее выделение игрока в WorldEdit как наш Selection
     * (только кубоид — иначе границы неоднозначны). null, если выделения
     * нет, оно не кубоидное или WE недоступен.
     */
    public Selection selection(Player player) {
        BlockVector3[] pts = points(player);
        if (pts == null) {
            return null;
        }
        return new Selection(player.getWorld(), pts[0], pts[1]);
    }

    /** Сигнатура выделения WorldEdit — для отслеживания изменений (tick-импорт). */
    public String signature(Player player) {
        BlockVector3[] pts = points(player);
        if (pts == null) {
            return null;
        }
        return player.getWorld().getName() + '|' + pts[0] + '|' + pts[1];
    }

    /**
     * Импортировать выделение WorldEdit в наше, если оно изменилось с
     * прошлой проверки. Так админ, выделив область топором //wand, видит
     * у нас то же выделение (и может создать регион через /rg create).
     *
     * <p>Импортируются ИСХОДНЫЕ точки WE (pos1/pos2), а не min/max: первый
     * клик топором становится первой точкой выделения QQRegions — так же,
     * как при /rg select pos1|pos2.
     *
     * <p>Пропускается, если у игрока идёт наша интерактивная сессия: там
     * источник истины — наши кнопки, а не чужой топор.
     *
     * @return true — выделение обновилось.
     */
    public boolean importIfChanged(Player player) {
        if (plugin.selections().session(player) != null) {
            // Наша сессия владеет выделением — чужой инструмент не трогаем.
            // Сигнатуру запоминаем, чтобы после конца сессии старое выделение
            // WE не затерло то, что игрок выбрал в интерактивном режиме.
            lastImported.put(player.getUniqueId(), signature(player));
            return false;
        }
        String sig = signature(player);
        String prev = lastImported.get(player.getUniqueId());
        if (sig == null) {
            // Выделения WE нет — забываем прошлый сигнал, чтобы следующее
            // появление выделения считалось изменением.
            if (prev != null) {
                lastImported.remove(player.getUniqueId());
            }
            return false;
        }
        if (sig.equals(prev)) {
            // Выделение WE не менялось с прошлой проверки - ничего не делаем.
            // Важно: так мы НЕ затираем выделение QQRegions, если игрок менял
            // его своими командами (/rg select ...) - сигнал WE тот же.
            return false;
        }
        lastImported.put(player.getUniqueId(), sig);
        Selection sel = selection(player);
        if (sel == null) {
            return false;
        }
        SelectionManager mgr = plugin.selections();
        Selection current = mgr.get(player);
        if (current != null && current.sameAs(sel)) {
            // Уже то же самое - просто запомнили сигнал.
            return false;
        }
        Selection next = mgr.clampToWorld(sel);
        // Какая точка изменилась - та и «последняя поставленная» (цвет объёма).
        int lastPoint = 2;
        if (current != null && !current.getPos(1).equals(next.getPos(1))) {
            lastPoint = 1;
        }
        mgr.set(player, next.withLastPoint(lastPoint));
        mgr.touch(player);
        plugin.dbg("WE selection imported for " + player.getName() + ": " + sig);
        return true;
    }

    /**
     * Записать наше выделение в WE-селекцию игрока (исходные pos1/pos2, порядок
     * точек сохраняется), чтобы sVis/WE не показывали устаревшую область.
     * Сигнатуру запоминаем — наша же запись не импортируется обратно.
     */
    public boolean push(Player player, Selection sel) {
        if (sel == null || !available()) {
            return false;
        }
        try {
            LocalSession s = session(player);
            if (s == null) {
                return false;
            }
            com.sk89q.worldedit.world.World w = BukkitAdapter.adapt(sel.getWorld());
            s.setRegionSelector(w, new com.sk89q.worldedit.regions.selector.CuboidRegionSelector(
                    w, sel.getPos(1), sel.getPos(2)));
            lastImported.put(player.getUniqueId(), signature(player));
            return true;
        } catch (Throwable t) {
            plugin.dbg("WE push failed for " + player.getName() + ": " + t);
            return false;
        }
    }

    /** Очистить WE-селекцию игрока (полный сброс границ). */
    public void clearSelector(Player player) {
        if (!available()) {
            return;
        }
        try {
            LocalSession s = session(player);
            if (s == null) {
                return;
            }
            com.sk89q.worldedit.world.World w = BukkitAdapter.adapt(player.getWorld());
            s.getRegionSelector(w).clear();
            lastImported.remove(player.getUniqueId());
        } catch (Throwable t) {
            plugin.dbg("WE clear failed for " + player.getName() + ": " + t);
        }
    }

    /** Забыть последнее импортированное выделение (выход/смена мира/сброс). */
    public void forget(Player player) {
        lastImported.remove(player.getUniqueId());
    }

    /**
     * Запомнить текущее выделение WorldEdit как уже известное, НЕ импортируя
     * его в QQRegions. Нужно на входе/респавне: FAWE сохраняет выделение между
     * сессиями и рестартами, и без этого старая область при входе выглядела бы
     * как новое выделение (подсветка + боссбар «как будто я выделяю область»).
     * После любого реального изменения WE-выделения импорт снова заработает.
     */
    public void prime(Player player) {
        String sig = signature(player);
        if (sig == null) {
            lastImported.remove(player.getUniqueId());
        } else {
            lastImported.put(player.getUniqueId(), sig);
        }
    }

    /** Сбросить кэш (например, при выключении плагина). */
    public void clear() {
        lastImported.clear();
        available = null;
        lastCheck = 0L;
    }
}
