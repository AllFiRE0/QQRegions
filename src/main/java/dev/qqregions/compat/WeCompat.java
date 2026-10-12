package dev.qqregions.compat;

import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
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
     * Текущее выделение игрока в WorldEdit как наш Selection
     * (только кубоид — иначе границы неоднозначны). null, если выделения
     * нет, оно не кубоидное или WE недоступен.
     */
    public Selection selection(Player player) {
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
            return new Selection(player.getWorld(),
                    box.getMinimumPoint(), box.getMaximumPoint());
        } catch (Throwable t) {
            // IncompleteRegionException и прочее — просто «выделения нет».
            return null;
        }
    }

    /** Сигнатура выделения WorldEdit — для отслеживания изменений (tick-импорт). */
    public String signature(Player player) {
        Selection sel = selection(player);
        return sel == null ? null
                : sel.getWorld().getName() + '|' + sel.min() + '|' + sel.max();
    }

    /**
     * Импортировать выделение WorldEdit в наше, если оно изменилось с
     * прошлой проверки. Так админ, выделив область топором //wand, видит
     * у нас то же выделение (и может создать регион через /rg create).
     *
     * <p>Пропускается, если у игрока идёт наша интерактивная сессия: там
     * источник истины — наши кнопки, а не чужой топор.
     *
     * @return true — выделение обновилось.
     */
    public boolean importIfChanged(Player player) {
        if (plugin.selections().session(player) != null) {
            // Наша сессия владеет выделением — чужой инструмент не трогаем.
            lastImported.put(player.getUniqueId(), signature(player));
            return false;
        }
        String sig = signature(player);
        String prev = lastImported.get(player.getUniqueId());
        if (sig == null || sig.equals(prev)) {
            return false;
        }
        Selection sel = selection(player);
        if (sel == null) {
            return false;
        }
        SelectionManager mgr = plugin.selections();
        Selection current = mgr.get(player);
        if (current != null && current.sameAs(sel)) {
            // Уже то же самое — просто запоминаем, чтобы не проверять снова.
            lastImported.put(player.getUniqueId(), sig);
            return false;
        }
        mgr.set(player, mgr.clampToWorld(sel));
        lastImported.put(player.getUniqueId(), sig);
        mgr.touch(player);
        plugin.dbg("WE selection imported for " + player.getName() + ": " + sig);
        return true;
    }

    /** Забыть последнее импортированное выделение (выход/смена мира/сброс). */
    public void forget(Player player) {
        lastImported.remove(player.getUniqueId());
    }

    /** Сбросить кэш (например, при выключении плагина). */
    public void clear() {
        lastImported.clear();
        available = null;
        lastCheck = 0L;
    }
}
