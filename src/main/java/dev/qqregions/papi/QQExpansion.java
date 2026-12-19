package dev.qqregions.papi;

import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import dev.qqregions.QQRegions;
import dev.qqregions.config.SelectionTemplate;
import dev.qqregions.selection.Selection;
import dev.qqregions.selection.SelectStatus;
import dev.qqregions.wg.Wg;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Собственное расширение PlaceholderAPI: %qqregions_*%
 *
 * <p>Поддерживаемые форматы:
 * <ul>
 *   <li><b>Текущий контекст</b> - регион, в котором стоит игрок, и выделение
 *       самого игрока.</li>
 *   <li><b>Контекст региона</b> - {@code %qqregions_region_<мир>:<территория>_<поле>%}.
 *       Территория может быть и просто именем (тогда берётся мир игрока), и
 *       вложенным плейсхолдером ({@code %qqregions_region_{worldguard_region_name}_flags%}).</li>
 *   <li><b>Координаты выделения в разных форматах</b> - {@code _x,y,z}, {@code _x;y;z},
 *       {@code _x.y.z}, {@code _x y z}; можно указать регион:
 *       {@code %qqregions_selection_pos2_<регион>_x,y,z%} (pos1 = минимальный угол,
 *       pos2 = максимальный угол региона).</li>
 *   <li><b>Индексированные списки</b> - флаги, владельцы, участники, регионы игрока:
 *       {@code _1}, {@code _2}, ... Для флагов есть исключения:
 *       {@code %qqregions_region_<регион>_flag_1_r:pvp,build-allow%}.</li>
 * </ul>
 */
public class QQExpansion extends PlaceholderExpansion {

    /** Формат координат: x<разделитель>y<разделитель>z (запятая/точка/точка с запятой/пробел). */
    private static final Pattern COORD_FORMAT = Pattern.compile("x([,;.\\s]+)y([,;.\\s]+)z$");

    /** Кэш «сколько игроков внутри региона» (обновляется раз в секунду). */
    private final Map<String, Integer> insideCache = new HashMap<>();
    private long insideCacheAt;

    private final QQRegions plugin;

    public QQExpansion(QQRegions plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "qqregions";
    }

    @Override
    public String getAuthor() {
        return "AllF1RE";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    /** Список заполнителей для подсказок PlaceholderAPI
     *  (/papi parse <игрок> %qqregions_ ...). Без него PAPI предлагает
     *  только %qqregions_% и ничего после «_». */
    @Override
    public java.util.List<String> getPlaceholders() {
        return java.util.List.of(
                "%qqregions_selection_active%",
                "%qqregions_selection_blocks%",
                "%qqregions_selection_size%",
                "%qqregions_selection_max_blocks%",
                "%qqregions_selection_min_blocks%",
                "%qqregions_selection_chunks%",
                "%qqregions_selection_percent%",
                "%qqregions_selection_over_limit%",
                "%qqregions_selection_below_min%",
                "%qqregions_selection_conflict%",
                "%qqregions_selection_height_top%",
                "%qqregions_selection_height_bottom%",
                "%qqregions_selection_conflict_regions%",
                "%qqregions_selection_conflict_count%",
                "%qqregions_selection_pos1%",
                "%qqregions_selection_pos2%",
                "%qqregions_selection_pos1_x%",
                "%qqregions_selection_pos1_y%",
                "%qqregions_selection_pos1_z%",
                "%qqregions_selection_pos2_x%",
                "%qqregions_selection_pos2_y%",
                "%qqregions_selection_pos2_z%",
                "%qqregions_selection_pos1_x,y,z%",
                "%qqregions_selection_pos1_x;y;z%",
                "%qqregions_selection_pos1_x.y.z%",
                "%qqregions_selection_pos1_x y z%",
                "%qqregions_selection_pos2_x,y,z%",
                "%qqregions_selection_pos2_x;y;z%",
                "%qqregions_selection_pos2_x.y.z%",
                "%qqregions_selection_pos2_x y z%",
                "%qqregions_selection_pos1_<регион>_x,y,z%",
                "%qqregions_selection_pos2_<регион>_x,y,z%",
                "%qqregions_region_current%",
                "%qqregions_region_size%",
                "%qqregions_region_viewing%",
                "%qqregions_region_expelled%",
                "%qqregions_region_players_count%",
                "%qqregions_region_owners_count%",
                "%qqregions_region_members_count%",
                "%qqregions_region_exists%",
                "%qqregions_eco_balance%",
                "%qqregions_eco_balance_symbol%",
                "%qqregions_eco_balance_raw%",
                "%qqregions_eco_has_<сумма>%",
                "%qqregions_market_listings%",
                "%qqregions_raid_active%",
                "%qqregions_raid_state%",
                "%qqregions_raid_region%",
                "%qqregions_raid_world%",
                "%qqregions_raid_clan%",
                "%qqregions_raid_thief%",
                "%qqregions_raid_players%",
                "%qqregions_raid_remaining%",
                "%qqregions_raid_time%",
                "%qqregions_raid_cooldown%",
                "%qqregions_region_price_<мир>:<территория>%",
                "%qqregions_region_for_sale_<мир>:<территория>%",
                "%qqregions_region_for_rent_<мир>:<территория>%",
                "%qqregions_region_owner_<мир>:<территория>%",
                "%qqregions_region_rent_time_<мир>:<территория>%",
                "%qqregions_region_flags%",
                "%qqregions_region_flag_<флаг>%",
                "%qqregions_region_flag_<номер>%",
                "%qqregions_region_flag_<номер>_r:<исключить,через,запятую>%",
                "%qqregions_region_flags_<номер>%",
                "%qqregions_region_<регион>_flags%",
                "%qqregions_region_<регион>_flag_<номер>%",
                "%qqregions_region_<регион>_flag_name_<номер>%",
                "%qqregions_region_<регион>_flag_value_<номер>%",
                "%qqregions_region_<регион>_flag_count%",
                "%qqregions_region_<регион>_owners%",
                "%qqregions_region_<регион>_owner_<номер>%",
                "%qqregions_region_<регион>_owners_count%",
                "%qqregions_region_<регион>_members%",
                "%qqregions_region_<регион>_member_<номер>%",
                "%qqregions_region_<регион>_members_count%",
                "%qqregions_region_<регион>_size%",
                "%qqregions_region_<регион>_role%",
                "%qqregions_region_<регион>_owner_is%",
                "%qqregions_region_<регион>_owner_is_<игрок>%",
                "%qqregions_region_<регион>_member_is%",
                "%qqregions_region_<регион>_member_is_<игрок>%",
                "%qqregions_region_<регион>_has_player%",
                "%qqregions_region_<регион>_has_player_<игрок>%",
                "%qqregions_region_<регион>_role_<игрок>%",
                "%qqregions_region_<регион>_players_count%",
                "%qqregions_region_<регион>_players%",
                "%qqregions_region_<регион>_expelled%",
                "%qqregions_region_<регион>_name%",
                "%qqregions_region_<регион>_world%",
                "%qqregions_region_owners%",
                "%qqregions_region_owner_is%",
                "%qqregions_region_member_is%",
                "%qqregions_region_role%",
                "%qqregions_region_owned%",
                "%qqregions_region_owned_<номер>%",
                "%qqregions_region_membed%",
                "%qqregions_region_membered%",
                "%qqregions_region_membed_<номер>%",
                "%qqregions_region_membered_<номер>%",
                "%qqregions_player_owned_regions%",
                "%qqregions_player_owned_count%",
                "%qqregions_player_owned_regions_<номер>%",
                "%qqregions_player_membered_regions%",
                "%qqregions_player_membered_count%",
                "%qqregions_player_membered_regions_<номер>%",
                "%qqregions_nearby_region%",
                "%qqregions_nearby_region_distance%",
                "%qqregions_nearby_region_count%",
                "%qqregions_nearby_region_count_<радиус>%",
                "%qqregions_nearby_region_distance_<радиус>%",
                "%qqregions_distance_<территория>_blocks%",
                "%qqregions_distance_<территория>_chunks%",
                "%qqregions_distance_<территория>_auto%",
                "%qqregions_distance_<территория>_<игрок>_blocks%",
                "%qqregions_distance_<территория>_<игрок>_chunks%",
                "%qqregions_distance_<территория>_<игрок>_auto%",
                "%qqregions_distance_<территория>_<игрок>_auto_##.##%",
                "%qqregions_distance_<x,y,z[,мир]>_blocks%",
                "%qqregions_distance_<x,y,z[,мир]>_auto%",
                "%qqregions_distance_<x,y,z[,мир]>_<игрок>_chunks%",
                "%qqregions_gps%",
                "%qqregions_gps_active%",
                "%qqregions_gps_time%",
                "%qqregions_gps_distance%",
                "%qqregions_gps_region%",
                "%qqregions_gps_target_x%",
                "%qqregions_gps_target_y%",
                "%qqregions_gps_target_z%",
                "%qqregions_gps_target_world%",
                "%qqregions_player_x%",
                "%qqregions_player_y%",
                "%qqregions_player_z%",
                "%qqregions_player_world%",
                "%qqregions_player_name%"
        );
    }

    @Override
    public String onRequest(OfflinePlayer offline, String params) {
        if (params == null) {
            return "";
        }
        // OfflinePlayer-обёртка онлайн-игрока -> настоящий Player (иначе все
        // проверки «offline instanceof Player» ниже дают пустоту).
        Player live = online(offline);
        if (live != null) {
            offline = live;
        }
        switch (params) {
            case "selection_active":
                return isOnline(offline) ? yesNo(plugin.selections().has((Player) offline)) : "no";
            case "selection_blocks":
            case "selection_size":
                return String.valueOf(blocks(offline));
            case "selection_max_blocks":
                return String.valueOf(maxBlocks(offline));
            case "selection_min_blocks":
                return String.valueOf(minBlocks(offline));
            case "selection_chunks":
                return String.valueOf(chunks(offline));
            case "selection_percent":
                long max = maxBlocks(offline);
                long cur = blocks(offline);
                if (max <= 0) {
                    return "100";
                }
                return String.valueOf(Math.min(100L, cur * 100 / max));
            case "selection_over_limit":
                if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
                    return "no";
                }
                return yesNo(plugin.selections().overLimit(p, plugin.selections().get(p)));
            case "selection_below_min":
                if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
                    return "no";
                }
                return yesNo(plugin.selections().belowMin(p, plugin.selections().get(p)));
            case "selection_conflict":
                if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
                    return "no";
                }
                return yesNo(!plugin.wg().intersecting(plugin.selections().get(p)).isEmpty());
            case "selection_height_top":
                return heightTop(offline);
            case "selection_height_bottom":
                return heightBottom(offline);
            case "selection_conflict_regions":
                return conflictRegions(offline);
            case "selection_conflict_count":
                return String.valueOf(conflictCount(offline));
            case "selection_pos1_x":
                return selCoord(offline, 1, 0);
            case "selection_pos1_y":
                return selCoord(offline, 1, 1);
            case "selection_pos1_z":
                return selCoord(offline, 1, 2);
            case "selection_pos2_x":
                return selCoord(offline, 2, 0);
            case "selection_pos2_y":
                return selCoord(offline, 2, 1);
            case "selection_pos2_z":
                return selCoord(offline, 2, 2);
            case "selection_pos1":
                return selectionPosText(offline, 1, ", ");
            case "selection_pos2":
                return selectionPosText(offline, 2, ", ");
            case "region_current":
                if (!(offline instanceof Player p)) {
                    return "";
                }
                var region = plugin.wg().current(p);
                return region == null ? "" : region.getId();
            case "region_flags":
                return regionFlags(offline);
            case "region_owners":
                return currentOwnerNames(offline);
            case "region_members":
                return currentMemberNames(offline);
            case "region_owner_is":
                return currentRoleIs(offline, true);
            case "region_member_is":
                return currentRoleIs(offline, false);
            case "region_role":
                return currentRole(offline);
            case "region_size":
                return regionSize(cur(offline));
            case "region_viewing":
                return viewing(offline);
            case "region_expelled":
                return plugin.wg().lastExpelled(cur(offline));
            case "region_exists":
                return yesNo(cur(offline) != null);
            case "region_players_count":
                return String.valueOf(playersInside(currentResolved(offline)));
            case "region_owners_count":
                return String.valueOf(ownerNames(cur(offline)).size());
            case "region_members_count":
                return String.valueOf(memberNames(cur(offline)).size());
            case "region_owned":
                return String.join(plugin.config().ownedSeparator(), ownedOrMembered(offline, true));
            case "region_membed":
            case "region_membered":
                return String.join(plugin.config().memberedSeparator(), ownedOrMembered(offline, false));
            case "eco_balance":
                return economy() ? plugin.market().economy().formatAmount(plugin.market().economy().balance(offline.getUniqueId())) : "";
            case "eco_balance_symbol":
                return economy() ? plugin.market().economy().symbol() : "";
            case "eco_balance_raw":
                return economy() ? String.valueOf(plugin.market().economy().balance(offline.getUniqueId())) : "";
            case "market_listings":
                return String.valueOf(plugin.market().offers().stream()
                        .filter(o -> o.status == dev.qqregions.market.Offer.Status.PENDING
                                || o.status == dev.qqregions.market.Offer.Status.ACTIVE)
                        .count());
            case "player_owned_regions":
                return String.join(plugin.config().ownedSeparator(), ownedOrMembered(offline, true));
            case "player_owned_count":
                return String.valueOf(ownedOrMembered(offline, true).size());
            case "player_membered_regions":
                return String.join(plugin.config().memberedSeparator(), ownedOrMembered(offline, false));
            case "player_membered_count":
                return String.valueOf(ownedOrMembered(offline, false).size());
            case "nearby_region":
                return nearestRegion(offline);
            case "nearby_region_distance":
                return nearestDistance(offline);
            case "nearby_region_count":
                return String.valueOf(countNearby(offline, 100));
            case "raid_active":
                return yesNo(plugin.raid().active());
            case "raid_state":
                return plugin.raid().stateName();
            case "raid_region":
                return plugin.raid().regionName();
            case "raid_world":
                return plugin.raid().worldName();
            case "raid_clan":
                return plugin.raid().clanName();
            case "raid_thief":
                return plugin.raid().thiefName();
            case "raid_players":
            case "raid_count":
                return String.valueOf(plugin.raid().attackerCount());
            case "raid_total":
                return String.valueOf(plugin.raid().attackerCount());
            case "raid_remaining":
            case "raid_time":
                int rem = plugin.raid().remainingSeconds();
                return rem < 0 ? "0" : String.valueOf(rem);
            case "raid_cooldown":
                return String.valueOf(plugin.raid().cooldownSeconds());
            case "player_x":
                return offline instanceof Player p ? String.valueOf(p.getLocation().getBlockX()) : "";
            case "player_y":
                return offline instanceof Player p ? String.valueOf(p.getLocation().getBlockY()) : "";
            case "player_z":
                return offline instanceof Player p ? String.valueOf(p.getLocation().getBlockZ()) : "";
            case "player_world":
                return offline instanceof Player p ? p.getWorld().getName() : "";
            case "player_name":
                return offline == null ? "" : offline.getName() == null ? "" : offline.getName();
            case "gps":
                return gpsReady(offline) ? plugin.gps().compassText(offline.getUniqueId()) : "";
            case "gps_active":
                return gpsReady(offline) ? yesNo(plugin.gps().active(offline.getUniqueId())) : "no";
            case "gps_distance":
                return gpsReady(offline) ? plugin.gps().distance(offline.getUniqueId()) : "";
            case "gps_time":
                return gpsReady(offline) ? plugin.gps().remaining(offline.getUniqueId()) : "";
            case "gps_region":
                return gpsReady(offline) ? plugin.gps().targetName(offline.getUniqueId()) : "";
            case "gps_target_x":
                return gpsReady(offline) && plugin.gps().active(offline.getUniqueId())
                        ? fmtNum(plugin.gps().targetX(offline.getUniqueId())) : "";
            case "gps_target_y":
                return gpsReady(offline) && plugin.gps().active(offline.getUniqueId())
                        ? fmtNum(plugin.gps().targetY(offline.getUniqueId())) : "";
            case "gps_target_z":
                return gpsReady(offline) && plugin.gps().active(offline.getUniqueId())
                        ? fmtNum(plugin.gps().targetZ(offline.getUniqueId())) : "";
            case "gps_target_world":
                return gpsReady(offline) ? plugin.gps().targetWorld(offline.getUniqueId()) : "";
            default:
                break;
        }

        // ---------- дистанция до территории/координат ----------
        if (params.startsWith("distance_")) {
            String res = distanceParam(offline, params.substring("distance_".length()));
            if (res != null) {
                return res;
            }
        }

        // ---------- координаты выделения в разных форматах ----------
        if (params.startsWith("selection_pos1_")) {
            String res = selectionCoord(offline, 1, params.substring("selection_pos1_".length()));
            if (res != null) {
                return res;
            }
        }
        if (params.startsWith("selection_pos2_")) {
            String res = selectionCoord(offline, 2, params.substring("selection_pos2_".length()));
            if (res != null) {
                return res;
            }
        }

        // ---------- универсальный контекст региона ----------
        if (params.startsWith("region_")) {
            String res = regionScoped(offline, params.substring("region_".length()));
            if (res != null) {
                return res;
            }
        }

        // ---------- индексированные списки регионов игрока ----------
        if (params.startsWith("player_owned_regions_")) {
            Integer idx = indexOf(params.substring("player_owned_regions_".length()));
            if (idx != null) {
                return pick(ownedOrMembered(offline, true), idx);
            }
        }
        if (params.startsWith("player_membered_regions_")) {
            Integer idx = indexOf(params.substring("player_membered_regions_".length()));
            if (idx != null) {
                return pick(ownedOrMembered(offline, false), idx);
            }
        }
        if (params.startsWith("region_owned_")) {
            Integer idx = indexOf(params.substring("region_owned_".length()));
            if (idx != null) {
                return pick(ownedOrMembered(offline, true), idx);
            }
        }
        if (params.startsWith("region_membed_") || params.startsWith("region_membered_")) {
            String tail = params.startsWith("region_membed_")
                    ? params.substring("region_membed_".length())
                    : params.substring("region_membered_".length());
            Integer idx = indexOf(tail);
            if (idx != null) {
                return pick(ownedOrMembered(offline, false), idx);
            }
        }

        if (params.startsWith("raid_")) {
            String rest = params.substring("raid_".length());
            return raidParam(offline, rest);
        }
        if (params.startsWith("eco_has_")) {
            try {
                double amt = Double.parseDouble(params.substring("eco_has_".length()));
                return economy() ? yesNo(plugin.market().economy().has(offline.getUniqueId(), amt)) : "no";
            } catch (NumberFormatException e) {
                return "no";
            }
        }
        if (params.startsWith("region_price_")) {
            return priceOf(params.substring("region_price_".length()));
        }
        if (params.startsWith("region_for_sale_")) {
            return yesNo(null != activeOn(params.substring("region_for_sale_".length()), true));
        }
        if (params.startsWith("region_for_rent_")) {
            return yesNo(null != activeOn(params.substring("region_for_rent_".length()), false));
        }
        if (params.startsWith("region_owner_")) {
            return ownerOf(params.substring("region_owner_".length()));
        }
        if (params.startsWith("region_rent_time_")) {
            dev.qqregions.market.Offer o = activeOn(params.substring("region_rent_time_".length()), false);
            if (o == null) {
                return "";
            }
            String t = o.periodMillis <= 0 ? plugin.lang().get("menu.time-empty")
                    : new dev.qqregions.util.TimeFmt(plugin).format(o.periodMillis);
            return org.bukkit.ChatColor.stripColor(org.bukkit.ChatColor.translateAlternateColorCodes('&', t));
        }
        if (params.startsWith("nearby_region_count_")) {
            try {
                int rad = Integer.parseInt(params.substring("nearby_region_count_".length()));
                return String.valueOf(countNearby(offline, Math.max(0, rad)));
            } catch (NumberFormatException e) {
                return "0";
            }
        }
        if (params.startsWith("nearby_region_distance_")) {
            // Радиус (в блоках): сколько регионов найдено и до какого из них
            //距离... (в радиусе) - если ни одного, пусто.
            try {
                int rad = Integer.parseInt(params.substring("nearby_region_distance_".length()));
                return nearestDistanceInRadius(offline, Math.max(0, rad));
            } catch (NumberFormatException e) {
                return "";
            }
        }
        if (params.startsWith("region_flag_")) {
            return regionFlagCur(offline, params.substring("region_flag_".length()));
        }

        // ---------- Distance-compat (dist_* -> qqregions_*) ----------
        // Distance: %dist_region_<region_name>[_error]% => distance to region.
        // Our native form is %qqregions_region_<ctx>_<field>% / region_<name>_... so this is ambiguous.
        // We only treat it as Distance-compat when regionScoped could not resolve it AND the target is an
        // actual existing region name (or an explicit custom error suffix was provided).
        if (params.startsWith("region_")) {
            String rest = resolveNested(offline, params.substring("region_".length()));
            // Try full name first (region names may contain underscores).
            String full = rest.trim();
            ProtectedRegion maybeRegion = findRegion(offline, full);
            if (maybeRegion != null) {
                return distanceCompatRegionDistanceResolved(offline, full, null, maybeRegion);
            }
            // Then try stripping a trailing custom error suffix.
            String[] split = splitTrailingError(rest);
            if (split[1] != null) {
                String candidate = split[0].trim();
                ProtectedRegion maybe2 = findRegion(offline, candidate);
                if (maybe2 != null) {
                    return distanceCompatRegionDistanceResolved(offline, candidate, split[1], maybe2);
                }
                // Explicit error suffix but unknown region -> honor Distance-style error behavior.
                return errOr(split[1], "Region not found: " + candidate);
            }
        }
        if (params.startsWith("nearregion_")) {
            String res = distanceCompatNearRegion(offline, params.substring("nearregion_".length()));
            if (res != null) {
                return res;
            }
        }
        if (params.startsWith("region_owneramount_")) {
            String res = distanceCompatOwnerMemberAmount(offline, params.substring("region_owneramount_".length()), true);
            if (res != null) {
                return res;
            }
        }
        if (params.startsWith("region_memberamount_")) {
            String res = distanceCompatOwnerMemberAmount(offline, params.substring("region_memberamount_".length()), false);
            if (res != null) {
                return res;
            }
        }
        if (params.startsWith("region_consist_")) {
            String res = distanceCompatConsistCreator(offline, params.substring("region_consist_".length()), false);
            if (res != null) {
                return res;
            }
        }
        if (params.startsWith("region_creator_")) {
            String res = distanceCompatConsistCreator(offline, params.substring("region_creator_".length()), true);
            if (res != null) {
                return res;
            }
        }
        if (params.startsWith("region_owned_")) {
            String res = distanceCompatOwnedMembed(offline, params.substring("region_owned_".length()), true);
            if (res != null) {
                return res;
            }
        }
        if (params.startsWith("region_membed_")) {
            String res = distanceCompatOwnedMembed(offline, params.substring("region_membed_".length()), false);
            if (res != null) {
                return res;
            }
        }
        // Distance-compat: %qqregions_<player>,<world>,<x>,<y>,<z>[_error]%
        if (params.indexOf(',') >= 0 && !params.startsWith("distance_")) {
            String res = distanceCompatCoords(offline, params);
            if (res != null) {
                return res;
            }
        }
        return null;
    }

    // ============================================================
    //  Контекст региона: %qqregions_region_<контекст>_<поле>%
    // ============================================================

    /**
     * Универсальный разбор «регион + поле».
     *
     * <p>Контекст региона ищется от самого длинного к самому короткому:
     * {@code region_spawn_flag_3} → контекст «spawn», поле «flag_3»;
     * {@code region_world:spawn_flag_3} → контекст «world:spawn».
     * Если контекст не найден - используется текущий регион игрока.
     *
     * @return значение или null, если формат не наш (обработка продолжается
     *         в старых ветках выше).
     */
    private String regionScoped(OfflinePlayer offline, String rest) {
        String r = resolveNested(offline, rest);
        if (r == null || r.isEmpty()) {
            return null;
        }
        for (int len = r.length() - 1; len >= 1; len--) {
            if (r.charAt(len) != '_') {
                continue;
            }
            String ctx = r.substring(0, len);
            String field = r.substring(len + 1);
            if (field.isEmpty()) {
                continue;
            }
            Resolved res = resolveRegion(offline, ctx);
            if (res == null) {
                continue;
            }
            String out = regionField(offline, res, field);
            if (out != null) {
                return out;
            }
        }
        // без явного контекста - текущий регион игрока
        Resolved res = currentResolved(offline);
        if (res == null) {
            return null;
        }
        return regionField(offline, res, r);
    }

    /** Поле региона (после контекста). null - поле не распознано. */
    private String regionField(OfflinePlayer offline, Resolved res, String field) {
        if (field == null || field.isEmpty()) {
            return null;
        }
        // исключения из списка: "_r:pvp,build-allow"
        String excludes = null;
        int exIdx = field.indexOf("_r:");
        if (exIdx >= 0) {
            excludes = field.substring(exIdx + 3);
            field = field.substring(0, exIdx);
        }
        ProtectedRegion region = res.region();

        // ---------- флаги ----------
        if (field.equals("flags") || field.equals("flag")) {
            return joinFlags(flagEntries(region, excludes));
        }
        if (field.equals("flag_count")) {
            return String.valueOf(flagEntries(region, excludes).size());
        }
        if (field.startsWith("flags_")) {
            return pickFlag(flagEntries(region, excludes), field.substring("flags_".length()), null, null);
        }
        if (field.startsWith("flag_")) {
            String rest = field.substring("flag_".length());
            if (rest.startsWith("name_")) {
                return pickFlag(flagEntries(region, excludes), rest.substring("name_".length()), "name", null);
            }
            if (rest.startsWith("value_")) {
                return pickFlag(flagEntries(region, excludes), rest.substring("value_".length()), null, "value");
            }
            Integer idx = indexOf(rest);
            if (idx != null) {
                return pickFlag(flagEntries(region, excludes), rest, null, null);
            }
            // не номер, а имя флага - значение этого флага в регионе
            Flag<?> f = plugin.wg().flag(rest);
            if (f == null) {
                return "";
            }
            return plugin.wg().flagValue(res.world(), region, f);
        }

        // ---------- владельцы / участники ----------
        if (field.equals("owners")) {
            return String.join(plugin.config().ownersSeparator(), ownerNames(region));
        }
        if (field.equals("members")) {
            return String.join(plugin.config().membersSeparator(), memberNames(region));
        }
        if (field.equals("owners_count") || field.equals("owner_count")) {
            return String.valueOf(ownerNames(region).size());
        }
        if (field.equals("members_count") || field.equals("member_count")) {
            return String.valueOf(memberNames(region).size());
        }
        if (field.startsWith("owner_")) {
            String rest = field.substring("owner_".length());
            if (rest.equals("is")) {
                return yesNo(isOwner(res, playerUuid(offline)));
            }
            if (rest.startsWith("is_")) {
                return yesNo(isOwner(res, uuidOf(rest.substring("is_".length()))));
            }
            Integer idx = indexOf(rest);
            if (idx != null) {
                return pick(ownerNames(region), idx);
            }
            // «owner_<мир>:<регион>» - старое поведение (владелец оффера).
            if (rest.contains(":")) {
                return null;
            }
            // «owner_<регион>» - владельцы указанной территории
            Resolved other = resolveRegion(offline, rest);
            if (other != null) {
                return String.join(plugin.config().ownersSeparator(), ownerNames(other.region()));
            }
            return null;
        }
        if (field.startsWith("member_")) {
            String rest = field.substring("member_".length());
            if (rest.equals("is")) {
                return yesNo(isMember(res, playerUuid(offline)));
            }
            if (rest.startsWith("is_")) {
                return yesNo(isMember(res, uuidOf(rest.substring("is_".length()))));
            }
            Integer idx = indexOf(rest);
            if (idx != null) {
                return pick(memberNames(region), idx);
            }
            Resolved other = resolveRegion(offline, rest);
            if (other != null) {
                return String.join(plugin.config().membersSeparator(), memberNames(other.region()));
            }
            return null;
        }

        // ---------- проверки игроков ----------
        if (field.equals("has_player")) {
            return yesNo(hasPlayer(res, playerUuid(offline)));
        }
        if (field.startsWith("has_player_")) {
            return yesNo(hasPlayer(res, uuidOf(field.substring("has_player_".length()))));
        }
        if (field.equals("role")) {
            return roleOf(res, playerUuid(offline));
        }
        if (field.startsWith("role_")) {
            return roleOf(res, uuidOf(field.substring("role_".length())));
        }

        // ---------- общее ----------
        if (field.equals("size")) {
            return regionSize(region);
        }
        if (field.equals("name")) {
            return region.getId();
        }
        if (field.equals("world")) {
            return res.world() == null ? "" : res.world().getName();
        }
        if (field.equals("expelled")) {
            return plugin.wg().lastExpelled(region);
        }
        if (field.equals("exists")) {
            return "yes";
        }
        if (field.equals("players_count")) {
            return String.valueOf(playersInside(res));
        }
        if (field.equals("players")) {
            return String.join(", ", playersInsideNames(res));
        }
        if (field.equals("for_sale")) {
            return yesNo(null != activeOn(res, true));
        }
        if (field.equals("for_rent")) {
            return yesNo(null != activeOn(res, false));
        }
        if (field.equals("price")) {
            dev.qqregions.market.Offer o = activeOn(res, null);
            return o == null ? "0" : plugin.market().economy().formatAmount(o.price);
        }
        return null;
    }

    /** Флаги региона (сортировка по имени) с фильтром исключений. */
    private List<FlagEntry> flagEntries(ProtectedRegion region, String excludes) {
        List<FlagEntry> out = new ArrayList<>();
        if (region == null) {
            return out;
        }
        Set<String> ex = new HashSet<>();
        if (excludes != null) {
            for (String s : excludes.split(",")) {
                String t = s.trim().toLowerCase(Locale.ROOT);
                if (!t.isEmpty()) {
                    ex.add(t);
                }
            }
        }
        try {
            for (Map.Entry<Flag<?>, Object> e : region.getFlags().entrySet()) {
                Flag<?> key = e.getKey();
                if (key == null) {
                    continue;
                }
                String name = key.getName();
                if (ex.contains(name.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                Object val = e.getValue();
                out.add(new FlagEntry(name, val == null ? "" : val.toString().toLowerCase(Locale.ROOT)));
            }
        } catch (Throwable ignored) {
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    private String joinFlags(List<FlagEntry> list) {
        List<String> parts = new ArrayList<>();
        for (FlagEntry f : list) {
            parts.add(f.full());
        }
        return String.join(", ", parts);
    }

    /**
     * Флаг по индексу (1-based). mode: null - «имя:значение», "name" - имя,
     * "value" - значение. null - индекс не число (формат не наш).
     */
    private String pickFlag(List<FlagEntry> list, String idxRaw, String mode, String unused) {
        Integer idx = indexOf(idxRaw);
        if (idx == null) {
            return null;
        }
        if (idx < 1 || idx > list.size()) {
            return "";
        }
        FlagEntry f = list.get(idx - 1);
        if ("name".equals(mode)) {
            return f.name();
        }
        if ("value".equals(mode)) {
            return f.value();
        }
        return f.full();
    }

    // ============================================================
    //  Выделение: координаты в разных форматах
    // ============================================================

    /**
     * Координаты точки выделения в произвольном формате.
     *
     * <p>Поддерживается: {@code x,y,z}, {@code x;y;z}, {@code x.y.z}, {@code x y z}
     * и те же форматы с контекстом региона:
     * {@code selection_pos2_spawn_x,y,z} (pos1 - минимальный угол региона,
     * pos2 - максимальный).
     */
    private String selectionCoord(OfflinePlayer offline, int point, String rest) {
        String r = resolveNested(offline, rest);
        if (r == null) {
            return null;
        }
        Matcher m = COORD_FORMAT.matcher(r);
        if (!m.find()) {
            return null;
        }
        int start = m.start();
        String ctx = r.substring(0, start);
        if (ctx.endsWith("_")) {
            ctx = ctx.substring(0, ctx.length() - 1);
        }
        String sep = separatorOf(m.group(1));
        BlockVector3 v;
        if (ctx.isEmpty()) {
            if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
                return "";
            }
            v = plugin.selections().get(p).getPos(point);
        } else {
            Resolved res = resolveRegion(offline, ctx);
            if (res == null) {
                return "";
            }
            v = point == 1 ? res.region().getMinimumPoint() : res.region().getMaximumPoint();
        }
        return v.getBlockX() + sep + v.getBlockY() + sep + v.getBlockZ();
    }

    /** Разделитель координат из шаблона формата (запятая/точка/; /пробел). */
    private static String separatorOf(String raw) {
        if (raw == null || raw.isEmpty()) {
            return ",";
        }
        for (char c : raw.toCharArray()) {
            if (!Character.isWhitespace(c)) {
                return String.valueOf(c);
            }
        }
        return " ";
    }

    /** Точка выделения в виде «x, y, z» ("" если выделения нет). */
    private String selectionPosText(OfflinePlayer offline, int point, String sep) {
        if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
            return "";
        }
        BlockVector3 v = plugin.selections().get(p).getPos(point);
        return v.getBlockX() + sep + v.getBlockY() + sep + v.getBlockZ();
    }

    // ============================================================
    //  Вспомогательное
    // ============================================================

    /** GPS-менеджер создан и есть для кого считать. */
    private boolean gpsReady(OfflinePlayer offline) {
        return offline != null && plugin.gps() != null;
    }

    /**
     * Онлайн-игрок по OfflinePlayer: PAPI и другие плагины часто передают
     * OfflinePlayer-обёртку даже для игрока на сервере (instanceof Player тогда false).
     */
    private static Player online(OfflinePlayer offline) {
        if (offline == null) {
            return null;
        }
        if (offline instanceof Player p) {
            return p;
        }
        return offline.isOnline() ? offline.getPlayer() : null;
    }

    /** Раскрыть вложенные плейсхолдеры PAPI ({...} и %...%) в аргументе. */
    private String resolveNested(OfflinePlayer offline, String text) {
        if (text == null || offline == null || !plugin.config().placeholdersParseNested()) {
            return text;
        }
        if (text.indexOf('{') < 0 && text.indexOf('%') < 0) {
            return text;
        }
        String out = text;
        try {
            if (out.indexOf('{') >= 0) {
                out = me.clip.placeholderapi.PlaceholderAPI.setBracketPlaceholders(offline, out);
            }
            if (out.indexOf('%') >= 0) {
                out = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(offline, out);
            }
        } catch (Throwable t) {
            plugin.dbg("PAPI nested resolve failed: " + t);
            return text;
        }
        // Наши запасные {player_x} и т.п. (если сторонний плагин их не отдаёт)
        out = applyOwnNested(offline, out);
        return out;
    }

    /** Наши встроенные bracket-заполнители ({player_x} и т.п.). */
    private String applyOwnNested(OfflinePlayer offline, String text) {
        Player p = online(offline);
        if (text == null || text.indexOf('{') < 0 || p == null) {
            return text;
        }
        String out = text;
        if (out.contains("{player_x}")) {
            out = out.replace("{player_x}", String.valueOf(p.getLocation().getBlockX()));
        }
        if (out.contains("{player_y}")) {
            out = out.replace("{player_y}", String.valueOf(p.getLocation().getBlockY()));
        }
        if (out.contains("{player_z}")) {
            out = out.replace("{player_z}", String.valueOf(p.getLocation().getBlockZ()));
        }
        if (out.contains("{player_world}")) {
            out = out.replace("{player_world}", p.getWorld().getName());
        }
        if (out.contains("{player_name}")) {
            out = out.replace("{player_name}", p.getName());
        }
        if (out.contains("{player_uuid}")) {
            out = out.replace("{player_uuid}", p.getUniqueId().toString());
        }
        if (out.contains("{region_name}") || out.contains("{worldguard_region_name}")) {
            ProtectedRegion r = plugin.wg().current(p);
            String n = r == null ? "" : r.getId();
            out = out.replace("{region_name}", n).replace("{worldguard_region_name}", n);
        }
        return out;
    }

    /** Регион + мир по контексту ("", "имя", "мир:имя"). */
    private Resolved resolveRegion(OfflinePlayer offline, String rawCtx) {
        String ctx = rawCtx == null ? "" : rawCtx.trim();
        if (ctx.isEmpty()) {
            return currentResolved(offline);
        }
        int idx = ctx.lastIndexOf(':');
        if (idx > 0 && idx < ctx.length() - 1) {
            World w = Bukkit.getWorld(ctx.substring(0, idx));
            if (w != null) {
                ProtectedRegion r = plugin.wg().byName(w, ctx.substring(idx + 1).trim().toLowerCase(Locale.ROOT));
                if (r != null) {
                    return new Resolved(w, r);
                }
            }
        }
        String name = ctx.toLowerCase(Locale.ROOT);
        if (offline instanceof Player p) {
            ProtectedRegion r = plugin.wg().byName(p.getWorld(), name);
            if (r != null) {
                return new Resolved(p.getWorld(), r);
            }
        }
        for (World w : Bukkit.getWorlds()) {
            ProtectedRegion r = plugin.wg().byName(w, name);
            if (r != null) {
                return new Resolved(w, r);
            }
        }
        return null;
    }

    /** Текущий регион игрока вместе с миром (null - вне региона). */
    private Resolved currentResolved(OfflinePlayer offline) {
        if (!(offline instanceof Player p)) {
            return null;
        }
        ProtectedRegion r = plugin.wg().current(p);
        return r == null ? null : new Resolved(p.getWorld(), r);
    }

    /** UUID игрока, для которого запрошен плейсхолдер (null - консоль/неизвестен). */
    private UUID playerUuid(OfflinePlayer offline) {
        return offline == null ? null : offline.getUniqueId();
    }

    /** UUID по нику (онлайн - точно, офлайн - через кэш сервера). */
    private UUID uuidOf(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        String n = name.trim();
        Player online = Bukkit.getPlayerExact(n);
        if (online != null) {
            return online.getUniqueId();
        }
        try {
            return Bukkit.getOfflinePlayer(n).getUniqueId();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Владелец региона? */
    private boolean isOwner(Resolved res, UUID uuid) {
        return uuid != null && res != null && plugin.wg().isOwner(res.region(), uuid);
    }

    /** Участник (или владелец) региона? */
    private boolean isMember(Resolved res, UUID uuid) {
        return uuid != null && res != null && plugin.wg().isMember(res.region(), uuid);
    }

    /** Стоит ли игрок (по UUID) внутри региона прямо сейчас? */
    private boolean hasPlayer(Resolved res, UUID uuid) {
        if (uuid == null || res == null || res.world() == null) {
            return false;
        }
        Player p = Bukkit.getPlayer(uuid);
        if (p == null || !p.isOnline()) {
            return false;
        }
        if (!p.getWorld().equals(res.world())) {
            return false;
        }
        return contains(res.region(), p);
    }

    /** Роль игрока в регионе: OWNER / MEMBER / NONE ("" если неизвестен). */
    private String roleOf(Resolved res, UUID uuid) {
        if (uuid == null || res == null) {
            return "";
        }
        Player p = Bukkit.getPlayer(uuid);
        if (p != null && p.isOnline() && res.world() != null && p.getWorld().equals(res.world())) {
            return plugin.wg().role(res.region(), p).name();
        }
        if (plugin.wg().isOwner(res.region(), uuid)) {
            return Wg.RegionRole.OWNER.name();
        }
        if (plugin.wg().isMember(res.region(), uuid)) {
            return Wg.RegionRole.MEMBER.name();
        }
        return Wg.RegionRole.NONE.name();
    }

    /** Точка внутри региона? */
    private static boolean contains(ProtectedRegion region, Player p) {
        try {
            org.bukkit.Location l = p.getLocation();
            BlockVector3 v = BlockVector3.at(l.getBlockX(), l.getBlockY(), l.getBlockZ());
            return region.contains(v);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Сколько игроков онлайн внутри региона (с кэшем на секунду). */
    private int playersInside(Resolved res) {
        if (res == null || res.world() == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        if (now - insideCacheAt > 1000L) {
            insideCache.clear();
            insideCacheAt = now;
        }
        String key = res.world().getName() + ':' + res.region().getId();
        Integer cached = insideCache.get(key);
        if (cached != null) {
            return cached;
        }
        int count = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.getWorld().equals(res.world())) {
                continue;
            }
            if (contains(res.region(), p)) {
                count++;
            }
        }
        insideCache.put(key, count);
        return count;
    }

    /** Имена игроков онлайн внутри региона. */
    private List<String> playersInsideNames(Resolved res) {
        List<String> out = new ArrayList<>();
        if (res == null || res.world() == null) {
            return out;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.getWorld().equals(res.world())) {
                continue;
            }
            if (contains(res.region(), p)) {
                out.add(p.getName());
            }
        }
        return out;
    }

    /** Объём региона в блоках ("" если региона нет). */
    private String regionSize(ProtectedRegion region) {
        if (region == null) {
            return "0";
        }
        try {
            return String.valueOf(region.volume());
        } catch (Throwable t) {
            return "0";
        }
    }

    /** Есть ли у игрока право просмотра (placeholders.viewing-permission). */
    private String viewing(OfflinePlayer offline) {
        if (!(offline instanceof Player p)) {
            return "no";
        }
        String perm = plugin.config().placeholdersViewingPermission();
        if (perm == null || perm.trim().isEmpty()) {
            return "yes";
        }
        return yesNo(p.hasPermission(perm.trim()));
    }

    /** Имена владельцев региона. */
    private List<String> ownerNames(ProtectedRegion region) {
        List<String> names = new ArrayList<>();
        if (region == null) {
            return names;
        }
        for (Wg.Participant part : plugin.wg().participants(region)) {
            if (part.owner()) {
                names.add(part.name());
            }
        }
        return names;
    }

    /** Имена участников региона. */
    private List<String> memberNames(ProtectedRegion region) {
        List<String> names = new ArrayList<>();
        if (region == null) {
            return names;
        }
        for (Wg.Participant part : plugin.wg().participants(region)) {
            if (!part.owner()) {
                names.add(part.name());
            }
        }
        return names;
    }

    /** Число из строки (null - не число). */
    private static Integer indexOf(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Элемент списка по индексу (1-based); "" - вне диапазона. */
    private static String pick(List<String> list, int index) {
        if (index < 1 || index > list.size()) {
            return "";
        }
        return list.get(index - 1);
    }

    // ============================================================
    //  Дистанция: %qqregions_distance_<цель>[_<игрок>]_<mode>[_<формат>]%
    // ============================================================

    /** Разбор параметров дистанции. null - формат не наш. */
    private String distanceParam(OfflinePlayer offline, String rest) {
        String r = resolveNested(offline, rest);
        if (r == null) {
            return null;
        }
        // 1) режим: последний из _auto / _blocks / _chunks
        int modeAt = -1;
        String mode = null;
        for (String m : new String[]{"auto", "blocks", "chunks"}) {
            int i = r.lastIndexOf("_" + m);
            if (i > modeAt) {
                modeAt = i;
                mode = m;
            }
        }
        if (modeAt < 0) {
            return null;
        }
        String targetPart = r.substring(0, modeAt);
        if (targetPart.isEmpty()) {
            return null;
        }
        String formatPart = r.substring(modeAt + mode.length() + 1); // после "_<mode>"

        // 2) формат: default / шаблон числа / суффикс
        java.text.DecimalFormat fmt = null;
        String suffix = "";
        if (formatPart.startsWith("_")) {
            formatPart = formatPart.substring(1);
        }
        if (!formatPart.isEmpty()) {
            if (formatPart.startsWith("default")) {
                String s = formatPart.substring("default".length());
                if (s.startsWith("_")) {
                    suffix = s.substring(1);
                }
            } else {
                int us = formatPart.indexOf('_');
                String pattern = us > 0 ? formatPart.substring(0, us) : formatPart;
                if (us > 0) {
                    suffix = formatPart.substring(us + 1);
                }
                if (pattern != null && !pattern.isEmpty() && looksLikeNumberPattern(pattern)) {
                    try {
                        fmt = new java.text.DecimalFormat(pattern);
                    } catch (Throwable ignored) {
                        // не шаблон числа -> значит это суффикс
                        suffix = formatPart;
                    }
                } else {
                    suffix = formatPart;
                }
            }
        }

        // 3) цель: координаты x,y,z[,мир] или территория [+ игрок]
        DistTarget t = resolveDistanceTarget(offline, targetPart);
        if (t == null || !t.valid) {
            return "";
        }
        Player viewer = t.player != null ? t.player : online(offline);
        if (viewer == null || !viewer.isOnline()) {
            return "";
        }
        // Цель в другом мире - дистанция не имеет смысла.
        if (t.world != null && !t.world.equals(viewer.getWorld())) {
            return "";
        }
        double dist = distance(viewer, t);
        // 4) значение
        long value;
        boolean chunks;
        if ("chunks".equals(mode)) {
            chunks = true;
        } else if ("blocks".equals(mode)) {
            chunks = false;
        } else {
            chunks = dist > 16.0D;
        }
        double shown = chunks ? dist / 16.0D : dist;
        if (dist < 0.5D && !suffix.isEmpty()) {
            return suffix;
        }
        if (dist < 0.5D) {
            return "0";
        }
        String text;
        if (fmt != null) {
            text = fmt.format(shown);
        } else {
            long rounded = chunks ? (long) Math.floor(shown) : Math.round(shown);
            text = String.valueOf(rounded);
        }
        return suffix.isEmpty() ? text : text + suffix;
    }

    /** Похожа ли строка на шаблон числа DecimalFormat (есть # или 0). */
    private static boolean looksLikeNumberPattern(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '#' || c == '0') {
                return true;
            }
        }
        return false;
    }

    /** Расстояние от игрока до цели (3D). */
    private static double distance(Player p, DistTarget t) {
        org.bukkit.Location pl = p.getLocation();
        double dx = pl.getX() - t.x;
        double dy = pl.getY() - t.y;
        double dz = pl.getZ() - t.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Цель дистанции: «x,y,z[,мир]» или «территория[_игрок]».
     * valid=false - не распознали (неверные координаты/региона нет).
     */
    private DistTarget resolveDistanceTarget(OfflinePlayer offline, String part) {
        if (part == null || part.isEmpty()) {
            return null;
        }
        // координаты
        if (part.contains(",")) {
            String[] c = part.split(",", 4);
            if (c.length >= 3) {
                try {
                    double x = Double.parseDouble(c[0].trim());
                    double y = Double.parseDouble(c[1].trim());
                    double z = Double.parseDouble(c[2].trim());
                    World cw = null;
                    Player cp = null;
                    if (c.length == 4 && !c[3].trim().isEmpty()) {
                        // «мир» или «мир_игрок» (в имени мира тоже бывают '_').
                        String rest = c[3].trim();
                        cw = Bukkit.getWorld(rest);
                        if (cw == null) {
                            for (int i = rest.length() - 1; i >= 1; i--) {
                                if (rest.charAt(i) != '_') {
                                    continue;
                                }
                                World w = Bukkit.getWorld(rest.substring(0, i));
                                Player pl = findPlayer(rest.substring(i + 1));
                                if (w != null && pl != null) {
                                    cw = w;
                                    cp = pl;
                                    break;
                                }
                            }
                        }
                        if (cw == null) {
                            return new DistTarget(0, 0, 0, null, null, false);
                        }
                    }
                    return new DistTarget(x, y, z, cw, cp, true);
                } catch (NumberFormatException e) {
                    return new DistTarget(0, 0, 0, null, null, false);
                }
            }
            return new DistTarget(0, 0, 0, null, null, false);
        }
        // территория [+ игрок]: ищем самое длинное имя региона, которое есть
        ProtectedRegion region = null;
        World world = null;
        Player other = null;
        for (int i = part.length() - 1; i >= 1; i--) {
            if (part.charAt(i) != '_') {
                continue;
            }
            String reg = part.substring(0, i);
            String who = part.substring(i + 1);
            ProtectedRegion rr = findRegion(offline, reg);
            if (rr == null) {
                continue;
            }
            Player pp = findPlayer(who);
            if (pp == null) {
                continue;
            }
            region = rr;
            world = regionWorld(offline, rr);
            other = pp;
            break;
        }
        if (region == null) {
            ProtectedRegion rr = findRegion(offline, part);
            if (rr == null) {
                return new DistTarget(0, 0, 0, null, null, false);
            }
            region = rr;
            world = regionWorld(offline, rr);
        }
        com.sk89q.worldedit.math.BlockVector3 mn = region.getMinimumPoint();
        com.sk89q.worldedit.math.BlockVector3 mx = region.getMaximumPoint();
        double x = (mn.getBlockX() + mx.getBlockX()) / 2.0D + 0.5D;
        double y = (mn.getBlockY() + mx.getBlockY()) / 2.0D + 0.5D;
        double z = (mn.getBlockZ() + mx.getBlockZ()) / 2.0D + 0.5D;
        return new DistTarget(x, y, z, world, other, true);
    }

    /** Регион по имени (мир запроса, затем все миры). */
    private ProtectedRegion findRegion(OfflinePlayer offline, String name) {
        String n = name.trim().toLowerCase(Locale.ROOT);
        if (n.isEmpty()) {
            return null;
        }
        Player p = online(offline);
        if (p != null) {
            ProtectedRegion r = plugin.wg().byName(p.getWorld(), n);
            if (r != null) {
                return r;
            }
        }
        for (World w : Bukkit.getWorlds()) {
            ProtectedRegion r = plugin.wg().byName(w, n);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    /** Игрок по нику (онлайн, иначе офлайн-кэш). */
    private Player findPlayer(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        return Bukkit.getPlayerExact(name.trim());
    }

    /** Мир региона (первый загруженный, где он найден). */
    private World regionWorld(OfflinePlayer offline, ProtectedRegion region) {
        for (World w : Bukkit.getWorlds()) {
            for (ProtectedRegion r : plugin.wg().all(w)) {
                if (r.getId().equalsIgnoreCase(region.getId())) {
                    return w;
                }
            }
        }
        Player p = online(offline);
        return p != null ? p.getWorld() : null;
    }

    /** Цель дистанции. */
    private static final class DistTarget {
        final double x;
        final double y;
        final double z;
        /** Мир цели (null - не важен, например координаты без мира). */
        final World world;
        /** не-null, если указан конкретный игрок (он и «наблюдатель» дистанции). */
        final Player player;
        final boolean valid;

        DistTarget(double x, double y, double z, World world, Player player, boolean valid) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.world = world;
            this.player = player;
            this.valid = valid;
        }
    }

    /** Координата точки выделения (1|2) по оси (0=x, 1=y, 2=z); "" если выделения нет. */
    private String selCoord(OfflinePlayer offline, int point, int axis) {
        if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
            return "";
        }
        BlockVector3 v = plugin.selections().get(p).getPos(point);
        switch (axis) {
            case 0:
                return String.valueOf(v.getBlockX());
            case 1:
                return String.valueOf(v.getBlockY());
            default:
                return String.valueOf(v.getBlockZ());
        }
    }

    /** Текущий регион игрока (null, если игрок вне регионов или офлайн). */
    private ProtectedRegion cur(OfflinePlayer offline) {
        return offline instanceof Player p ? plugin.wg().current(p) : null;
    }

    /** Установленные флаги текущего региона: "флаг:значение, ..." ("" вне региона). */
    private String regionFlags(OfflinePlayer offline) {
        ProtectedRegion r = cur(offline);
        if (r == null) {
            return "";
        }
        java.util.List<String> parts = new java.util.ArrayList<>();
        for (var e : r.getFlags().entrySet()) {
            if (e.getKey() == null || e.getValue() == null) {
                continue;
            }
            parts.add(e.getKey().getName() + ":"
                    + e.getValue().toString().toLowerCase(java.util.Locale.ROOT));
        }
        parts.sort(String::compareToIgnoreCase);
        return String.join(", ", parts);
    }

    /** Значение конкретного флага текущего региона: %qqregions_region_flag_<флаг>%. */
    private String regionFlagCur(OfflinePlayer offline, String flagName) {
        if (flagName == null || flagName.isEmpty()) {
            return "";
        }
        ProtectedRegion r = cur(offline);
        if (r == null) {
            return "";
        }
        Flag<?> f = plugin.wg().flag(flagName);
        if (f == null) {
            return "";
        }
        return plugin.wg().flagValue(offline instanceof Player p ? p.getWorld() : null, r, f);
    }

    private String currentOwnerNames(OfflinePlayer offline) {
        ProtectedRegion r = cur(offline);
        return r == null ? "" : joinPeople(r, true);
    }

    private String currentMemberNames(OfflinePlayer offline) {
        ProtectedRegion r = cur(offline);
        return r == null ? "" : joinPeople(r, false);
    }

    /** Владельцы или участники региона через разделитель из config.yml. */
    private String joinPeople(ProtectedRegion r, boolean owners) {
        String sep = owners ? plugin.config().ownersSeparator() : plugin.config().membersSeparator();
        java.util.List<String> names = new java.util.ArrayList<>();
        for (Wg.Participant part : plugin.wg().participants(r)) {
            if (part.owner() == owners) {
                names.add(part.name());
            }
        }
        return String.join(sep, names);
    }

    /** yes/no: игрок владелец (или участник) текущего региона. */
    private String currentRoleIs(OfflinePlayer offline, boolean wantOwner) {
        if (!(offline instanceof Player p)) {
            return "no";
        }
        ProtectedRegion r = plugin.wg().current(p);
        if (r == null) {
            return "no";
        }
        Wg.RegionRole role = plugin.wg().role(r, p);
        return yesNo(wantOwner ? role == Wg.RegionRole.OWNER : role == Wg.RegionRole.MEMBER);
    }

    /** Роль игрока в текущем регионе: OWNER | MEMBER | NONE ("" вне региона). */
    private String currentRole(OfflinePlayer offline) {
        if (!(offline instanceof Player p)) {
            return "";
        }
        ProtectedRegion r = plugin.wg().current(p);
        return r == null ? "" : plugin.wg().role(r, p).name();
    }

    /** Регионы, где игрок владелец (или участник). Онлайн - в текущем мире,
     *  офлайн - по всем загруженным мирам. У администратора владение = всё. */
    private java.util.List<String> ownedOrMembered(OfflinePlayer offline, boolean wantOwned) {
        java.util.List<String> out = new java.util.ArrayList<>();
        UUID u = offline.getUniqueId();
        Wg wg = plugin.wg();
        if (offline instanceof Player p) {
            for (ProtectedRegion r : wg.all(p.getWorld())) {
                if (plugin.config().isBannedRegion(r.getId())) {
                    continue;
                }
                Wg.RegionRole role = wg.role(r, p);
                if (wantOwned ? role == Wg.RegionRole.OWNER : role == Wg.RegionRole.MEMBER) {
                    out.add(r.getId());
                }
            }
        } else {
            for (org.bukkit.World w : plugin.getServer().getWorlds()) {
                for (ProtectedRegion r : wg.all(w)) {
                    if (plugin.config().isBannedRegion(r.getId())) {
                        continue;
                    }
                    boolean owner = wg.isOwner(r, u);
                    if (wantOwned) {
                        if (owner) {
                            out.add(r.getId());
                        }
                    } else if (wg.isMember(r, u) && !owner) {
                        out.add(r.getId());
                    }
                }
            }
        }
        out.sort(String::compareToIgnoreCase);
        return out;
    }

    private ProtectedRegion nearestOf(OfflinePlayer offline) {
        if (!(offline instanceof Player p)) {
            return null;
        }
        ProtectedRegion best = null;
        double bestD = Double.MAX_VALUE;
        org.bukkit.Location loc = p.getLocation();
        for (ProtectedRegion r : plugin.wg().all(p.getWorld())) {
            if (plugin.config().isBannedRegion(r.getId())) {
                continue;
            }
            double d = dist2d(loc, r);
            if (d < bestD) {
                bestD = d;
                best = r;
            }
        }
        return best;
    }

    /** Дистанция до ближайшего региона, но только если он в пределах радиуса. */
    private String nearestDistanceInRadius(OfflinePlayer offline, int radius) {
        if (!(offline instanceof Player p)) {
            return "";
        }
        org.bukkit.Location loc = p.getLocation();
        double best = -1;
        for (ProtectedRegion r : plugin.wg().all(p.getWorld())) {
            if (plugin.config().isBannedRegion(r.getId())) {
                continue;
            }
            double d = dist2d(loc, r);
            if (d <= radius && (best < 0 || d < best)) {
                best = d;
            }
        }
        return best < 0 ? "" : String.valueOf(Math.round(best));
    }

    private String nearestRegion(OfflinePlayer offline) {
        ProtectedRegion n = nearestOf(offline);
        return n == null ? "" : n.getId();
    }

    private String nearestDistance(OfflinePlayer offline) {
        if (!(offline instanceof Player p)) {
            return "";
        }
        ProtectedRegion n = nearestOf(offline);
        return n == null ? "" : String.valueOf(Math.round(dist2d(p.getLocation(), n)));
    }

    /** Регионов в мире игрока в радиусе radius блоков (2D, 0 - только занимаемые). */
    private int countNearby(OfflinePlayer offline, int radius) {
        if (!(offline instanceof Player p)) {
            return 0;
        }
        org.bukkit.Location loc = p.getLocation();
        int c = 0;
        for (ProtectedRegion r : plugin.wg().all(p.getWorld())) {
            if (plugin.config().isBannedRegion(r.getId())) {
                continue;
            }
            if (dist2d(loc, r) <= radius) {
                c++;
            }
        }
        return c;
    }

    /** Горизонтальное расстояние от точки до AABB региона (0, если точка внутри). */
    private static double dist2d(org.bukkit.Location loc, ProtectedRegion r) {
        BlockVector3 mn = r.getMinimumPoint();
        BlockVector3 mx = r.getMaximumPoint();
        double px = loc.getX();
        double pz = loc.getZ();
        double dx = clamp(px, mn.getBlockX(), mx.getBlockX()) - px;
        double dz = clamp(pz, mn.getBlockZ(), mx.getBlockZ()) - pz;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static double clamp(double v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private boolean economy() {
        return plugin.market().enabled();
    }

    /** Параметризованные raid-заполнители: world:region -> состояние рейда. */
    private String raidParam(OfflinePlayer offline, String rest) {
        // пока не различаем мир/регион - отдаём глобальное состояние
        if (!plugin.raid().active()) {
            return rest.equalsIgnoreCase("active") ? "no" : "";
        }
        switch (rest.toLowerCase(java.util.Locale.ROOT)) {
            case "active":
                return "yes";
            case "region":
                return plugin.raid().regionName();
            case "clan":
                return plugin.raid().clanName();
            case "thief":
                return plugin.raid().thiefName();
            case "time":
            case "remaining":
                int rem = plugin.raid().remainingSeconds();
                return rem < 0 ? "0" : String.valueOf(rem);
            case "count":
            case "players":
            case "total":
                return String.valueOf(plugin.raid().attackerCount());
            default:
                return "";
        }
    }

    private String priceOf(String key) {
        dev.qqregions.market.Offer o = activeOn(key, null);
        if (o == null) {
            return "0";
        }
        return plugin.market().economy().formatAmount(o.price);
    }

    private String ownerOf(String key) {
        dev.qqregions.market.Offer o = activeOn(key, null);
        if (o != null) {
            return plugin.market().nameOf(o.owner != null ? o.owner : o.seller);
        }
        String[] parts = key.split(":", 2);
        if (parts.length < 2) {
            return "";
        }
        org.bukkit.World w = org.bukkit.Bukkit.getWorld(parts[0]);
        com.sk89q.worldguard.protection.regions.ProtectedRegion r = w == null ? null : plugin.wg().byName(w, parts[1]);
        return w == null || r == null ? "" : plugin.wg().owners(r);
    }

    /** "мир:территория" -> активный оффер (или по типу kind). */
    private dev.qqregions.market.Offer activeOn(String key, Boolean saleWant) {
        String[] parts = key.split(":", 2);
        if (parts.length < 2) {
            return null;
        }
        org.bukkit.World w = org.bukkit.Bukkit.getWorld(parts[0]);
        com.sk89q.worldguard.protection.regions.ProtectedRegion r = w == null ? null : plugin.wg().byName(w, parts[1]);
        if (w == null || r == null) {
            return null;
        }
        return activeOn(w, r, saleWant);
    }

    /** Активный оффер по региону (с учётом типа - продажа/аренда). */
    private dev.qqregions.market.Offer activeOn(Resolved res, Boolean saleWant) {
        if (res == null || res.world() == null) {
            return null;
        }
        return activeOn(res.world(), res.region(), saleWant);
    }

    private dev.qqregions.market.Offer activeOn(org.bukkit.World w, ProtectedRegion r, Boolean saleWant) {
        dev.qqregions.market.Offer o = plugin.market().activeOn(w, r);
        if (o == null || (saleWant != null && (o.kind == dev.qqregions.market.Offer.Kind.SALE) != saleWant)) {
            return null;
        }
        return o;
    }

    private static boolean isOnline(OfflinePlayer p) {
        return p instanceof Player && p.isOnline();
    }

    /** Блоков от игрока до верхней границы выделения (0 если нет выделения). */
    private String heightTop(OfflinePlayer offline) {
        if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
            return "0";
        }
        return String.valueOf(SelectStatus.heightTop(plugin.selections().get(p), p));
    }

    /** Блоков от игрока до нижней границы выделения (0 если нет выделения). */
    private String heightBottom(OfflinePlayer offline) {
        if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
            return "0";
        }
        return String.valueOf(SelectStatus.heightBottom(plugin.selections().get(p), p));
    }

    /** Регионы, блокирующие создание и пересекающие выделение ("" если нет). */
    private String conflictRegions(OfflinePlayer offline) {
        if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
            return "";
        }
        java.util.List<ProtectedRegion> conflicts =
                SelectStatus.conflicting(plugin, plugin.selections().get(p));
        if (conflicts.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (ProtectedRegion r : conflicts) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(r.getId());
        }
        return sb.toString();
    }

    private int conflictCount(OfflinePlayer offline) {
        if (!(offline instanceof Player p) || !plugin.selections().has(p)) {
            return 0;
        }
        return SelectStatus.conflicting(plugin, plugin.selections().get(p)).size();
    }

    private long blocks(OfflinePlayer offline) {
        if (offline instanceof Player p && plugin.selections().has(p)) {
            return plugin.selections().get(p).volume();
        }
        return 0;
    }

    private long maxBlocks(OfflinePlayer offline) {
        if (offline instanceof Player p) {
            SelectionTemplate t = plugin.selections().template(p);
            return plugin.selections().isBypassed(p) ? Long.MAX_VALUE : t.getMaxBlocks();
        }
        return 0;
    }

    private long minBlocks(OfflinePlayer offline) {
        if (offline instanceof Player p) {
            return plugin.selections().template(p).getMinBlocks();
        }
        return 0;
    }

    private long chunks(OfflinePlayer offline) {
        if (offline instanceof Player p) {
            return plugin.selections().template(p).getChunks();
        }
        return 0;
    }

    // ============================================================
    //  Distance-compat (dist_* -> qqregions_*) port
    // ============================================================

    private String distanceCompatCoords(OfflinePlayer viewer, String params) {
        // Format: <player>,<world>,<x>,<y>,<z>[_error]
        String raw = resolveNested(viewer, params);
        String[] splitErr = splitTrailingError(raw);
        String actual = splitErr[0];
        String err = splitErr[1];
        String[] parts = actual.split(",", 5);
        if (parts.length != 5) {
            return err != null ? err : null;
        }
        String targetPlayerName = parts[0].trim();
        String worldName = parts[1].trim();
        if (!isNumeric(parts[2]) || !isNumeric(parts[3]) || !isNumeric(parts[4])) {
            return errOr(err, "Invalid coordinates");
        }
        Player targetPlayer = Bukkit.getPlayerExact(targetPlayerName);
        if (targetPlayer == null) {
            return errOr(err, "Player not found");
        }
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return errOr(err, "World not found");
        }
        try {
            double x = Double.parseDouble(parts[2].trim());
            double y = Double.parseDouble(parts[3].trim());
            double z = Double.parseDouble(parts[4].trim());
            double distance = targetPlayer.getLocation().distance(new org.bukkit.Location(world, x, y, z));
            debugDistance("coords", targetPlayerName + " -> " + worldName + "," + x + "," + y + "," + z + " = " + distance);
            return formatDistanceValue(distance, plugin.config().distanceFormat());
        } catch (Exception e) {
            return errOr(err, "Error");
        }
    }

    private String distanceCompatNearRegion(OfflinePlayer viewer, String rest) {
        String raw = resolveNested(viewer, rest);
        boolean wantName = raw.startsWith("name_");
        String body = wantName ? raw.substring("name_".length()) : raw;
        String[] splitErr = splitTrailingError(body);
        String targetName = splitErr[0].trim();
        String err = splitErr[1];
        if (targetName.isEmpty()) {
            return errOr(err, "Player name required");
        }
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            return errOr(err, "Player not found");
        }
        ProtectedRegion nearest = nearestOf(target);
        if (nearest == null) {
            return errOr(err, "No regions found");
        }
        if (wantName) {
            debugDistance("nearregion_name", targetName + " -> " + nearest.getId());
            return nearest.getId();
        }
        double d = dist2d(target.getLocation(), nearest);
        debugDistance("nearregion", targetName + " -> " + nearest.getId() + " = " + d);
        return formatDistanceValue(d, plugin.config().nearregionDistanceFormat());
    }

    private String distanceCompatOwnerMemberAmount(OfflinePlayer viewer, String rest, boolean owners) {
        String raw = resolveNested(viewer, rest);
        // Supports: <player> | <player>_<index> | <player>_<index>_<error> | <player>_<error>
        // Parse from the right: optional error (non-numeric), optional index (numeric)
        String errorMessage = null;
        String work = raw;
        int index = -1;
        // try trailing error then index
        int lastUnderscore = work.lastIndexOf('_');
        if (lastUnderscore > 0) {
            String tail = work.substring(lastUnderscore + 1);
            if (!tail.isEmpty() && !isInteger(tail)) {
                // could be error; check if before it there is an index
                String before = work.substring(0, lastUnderscore);
                int lu2 = before.lastIndexOf('_');
                if (lu2 > 0 && isInteger(before.substring(lu2 + 1))) {
                    index = Integer.parseInt(before.substring(lu2 + 1));
                    errorMessage = tail;
                    work = before.substring(0, lu2);
                } else {
                    errorMessage = tail;
                    work = before;
                }
            } else if (isInteger(tail)) {
                index = Integer.parseInt(tail);
                work = work.substring(0, lastUnderscore);
            }
        }
        String playerName = work.trim();
        if (playerName.isEmpty()) {
            return errOr(errorMessage, "Player name required");
        }
        OfflinePlayer target = resolveOfflineByName(playerName);
        List<String> regions = ownedOrMembered(target, owners);
        debugDistance(owners ? "owneramount" : "memberamount", playerName + " -> " + regions.size() + " idx=" + index);
        if (index > 0) {
            if (index <= regions.size()) {
                return regions.get(index - 1);
            }
            return errorMessage != null ? errorMessage : "";
        }
        return String.valueOf(regions.size());
    }

    private String distanceCompatOwnedMembed(OfflinePlayer viewer, String rest, boolean owners) {
        String raw = resolveNested(viewer, rest);
        String[] splitErr = splitTrailingError(raw);
        String playerName = splitErr[0].trim();
        String err = splitErr[1];
        if (playerName.isEmpty()) {
            return errOr(err, "Player name required");
        }
        OfflinePlayer target = resolveOfflineByName(playerName);
        List<String> regions = ownedOrMembered(target, owners);
        String sep = owners ? plugin.config().ownedSeparator() : plugin.config().memberedSeparator();
        debugDistance(owners ? "owned" : "membed", playerName + " -> " + regions);
        return String.join(sep, regions);
    }

    private String distanceCompatConsistCreator(OfflinePlayer viewer, String rest, boolean creatorOnly) {
        String raw = resolveNested(viewer, rest);
        String[] partsFull = raw.split(",", 2);
        if (partsFull.length < 2) {
            String[] splitErr = splitTrailingError(raw);
            return errOr(splitErr[1], "Player name and region name required");
        }
        String playerName = partsFull[0].trim();
        String regionNameFull = partsFull[1].trim();
        String err = null;
        String regionName = regionNameFull;
        // Try full name first (region names may contain '_', which Distance also uses as error separator).
        ProtectedRegion region = findRegion(viewer, regionNameFull);
        if (region == null) {
            String[] splitErr = splitTrailingError(regionNameFull);
            if (splitErr[1] != null) {
                err = splitErr[1];
                regionName = splitErr[0].trim();
                region = findRegion(viewer, regionName);
            }
        }
        if (regionName.isEmpty() || regionName.equalsIgnoreCase("__global__") || regionName.equalsIgnoreCase("global")) {
            return "false";
        }
        if (region == null) {
            return errOr(err, "Region not found: " + regionName);
        }
        OfflinePlayer target = resolveOfflineByName(playerName);
        UUID uuid = target.getUniqueId();
        boolean result;
        if (creatorOnly) {
            result = isOwnerOfRegion(region, uuid, playerName);
        } else {
            result = isOwnerOfRegion(region, uuid, playerName) || isMemberOfRegion(region, uuid, playerName);
        }
        debugDistance(creatorOnly ? "creator" : "consist", playerName + " in " + regionName + " = " + result);
        return result ? "true" : "false";
    }

    private String distanceCompatRegionDistance(OfflinePlayer viewer, String rest) {
        String raw = resolveNested(viewer, rest);
        String[] splitErr = splitTrailingError(raw);
        String regionName = splitErr[0].trim();
        String err = splitErr[1];
        if (regionName.isEmpty()) {
            return errOr(err, "Region name required");
        }
        ProtectedRegion region = findRegion(viewer, regionName);
        if (region == null) {
            return errOr(err, "Region not found: " + regionName);
        }
        return distanceCompatRegionDistanceResolved(viewer, regionName, err, region);
    }

    private String distanceCompatRegionDistanceResolved(OfflinePlayer viewer, String regionName, String err, ProtectedRegion region) {
        Player p = online(viewer);
        if (p == null || !p.isOnline()) {
            return errOr(err, "Player required");
        }
        World w = regionWorld(viewer, region);
        if (w != null && !w.equals(p.getWorld())) {
            return errOr(err, "Region not found: " + regionName);
        }
        double d = dist2d(p.getLocation(), region);
        debugDistance("region", regionName + " -> " + d);
        return formatDistanceValue(d, plugin.config().distanceFormat());
    }

    private static String[] splitTrailingError(String raw) {
        if (raw == null) return new String[] {"", null};
        int lastUnderscore = raw.lastIndexOf('_');
        if (lastUnderscore > 0) {
            String tail = raw.substring(lastUnderscore + 1);
            if (!tail.isEmpty() && !isNumeric(tail)) {
                return new String[] {raw.substring(0, lastUnderscore), tail};
            }
        }
        return new String[] {raw, null};
    }

    private static String errOr(String err, String def) {
        return err != null ? err : def;
    }

    private static boolean isNumeric(String str) {
        if (str == null || str.isEmpty()) return false;
        try {
            Double.parseDouble(str);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isInteger(String str) {
        if (str == null || str.isEmpty()) return false;
        for (int i = 0; i < str.length(); i++) {
            if (!Character.isDigit(str.charAt(i))) return false;
        }
        return true;
    }

    private OfflinePlayer resolveOfflineByName(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online;
        try {
            return Bukkit.getOfflinePlayer(name);
        } catch (Throwable t) {
            return Bukkit.getOfflinePlayer(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }
    }

    private boolean isOwnerOfRegion(ProtectedRegion region, UUID uuid, String playerName) {
        if (region == null) return false;
        if (uuid != null && region.getOwners().contains(uuid)) return true;
        return playerName != null && region.getOwners().contains(playerName);
    }

    private boolean isMemberOfRegion(ProtectedRegion region, UUID uuid, String playerName) {
        if (region == null) return false;
        if (uuid != null && region.getMembers().contains(uuid)) return true;
        return playerName != null && region.getMembers().contains(playerName);
    }

    private String formatDistanceValue(double distance, String format) {
        String f = format == null ? "chunks_blocks" : format.toLowerCase(Locale.ROOT).trim();
        switch (f) {
            case "blocks_decimal":
                return String.format(Locale.US, "%.2f", distance);
            case "blocks":
                return String.valueOf((int) Math.round(distance));
            case "chunks":
                return String.valueOf((int) (distance / 16.0D));
            case "chunks_blocks":
            default:
                int fullChunks = (int) (distance / 16.0D);
                int remainingBlocks = (int) (distance % 16.0D);
                return fullChunks + "." + remainingBlocks;
        }
    }

    private void debugDistance(String kind, String msg) {
        if (plugin != null && plugin.config() != null && plugin.config().distanceDebug()) {
            plugin.getLogger().info("[QQRegions][distance:" + kind + "] " + msg);
        }
    }

    private static String yesNo(boolean v) {
        return v ? "yes" : "no";
    }

    /** Число без дробной части (для координат GPS). */
    private static String fmtNum(double d) {
        return String.valueOf(Math.round(d));
    }

    /** Регион + мир, в котором он найден. */
    private record Resolved(World world, ProtectedRegion region) {
    }

    /** Флаг региона: имя и значение. */
    private record FlagEntry(String name, String value) {
        String full() {
            return name + ":" + value;
        }
    }
}
