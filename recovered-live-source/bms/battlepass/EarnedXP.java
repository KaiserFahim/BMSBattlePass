/*
 * Decompiled with CFR 0.152.
 */
package bms.battlepass;

import anotherlevel.r;
import bms.battlepass.BMSBattlePass;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.Plugin;

final class EarnedXP
implements Listener {
    final BMSBattlePass p;
    final DataSource db;
    final Method submit;
    final Method cache;
    final Method notify;
    final Map<UUID, Long> due = new HashMap<UUID, Long>();
    final Set<UUID> moved = new HashSet<UUID>();
    YamlConfiguration sources;
    String mode;
    long weekly;
    long daily;
    ZoneId zone;
    DayOfWeek firstDay;

    EarnedXP(BMSBattlePass bMSBattlePass) throws Exception {
        this.p = bMSBattlePass;
        Field field = r.class.getDeclaredField("hikari");
        field.setAccessible(true);
        this.db = (DataSource)field.get(bMSBattlePass.pass.getDatabaseManager());
        this.submit = r.class.getDeclaredMethod("submit", String.class, Runnable.class, Boolean.TYPE);
        this.submit.setAccessible(true);
        this.cache = r.class.getDeclaredMethod("cacheProgress", Player.class, Integer.TYPE, Integer.TYPE);
        this.cache.setAccessible(true);
        this.notify = r.class.getDeclaredMethod("notifyProgress", String.class, Integer.TYPE, Boolean.TYPE, Boolean.TYPE, Integer.TYPE);
        this.notify.setAccessible(true);
        try (Connection connection = this.db.getConnection();
             Statement statement = connection.createStatement();){
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS bms_bp_earned_daily (uuid TEXT NOT NULL, day TEXT NOT NULL, pass_id TEXT NOT NULL, xp INTEGER NOT NULL, PRIMARY KEY(uuid,day,pass_id))");
        }
        this.reload();
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)bMSBattlePass);
        Bukkit.getScheduler().runTaskTimer((Plugin)bMSBattlePass, this::tick, 20L, 20L);
    }

    void reload() {
        this.mode = this.p.getConfig().getString("xp-limit.mode", "WEEKLY").toUpperCase(Locale.ROOT);
        if (!List.of("WEEKLY", "DAILY", "NONE").contains(this.mode)) {
            throw new IllegalArgumentException("xp-limit.mode must be WEEKLY, DAILY or NONE");
        }
        this.weekly = this.p.getConfig().getLong("xp-limit.weekly", 60000L);
        this.daily = this.p.getConfig().getLong("xp-limit.daily", 8500L);
        if (this.weekly < 0L || this.daily < 0L) {
            throw new IllegalArgumentException("XP limits cannot be negative");
        }
        this.zone = ZoneId.of(this.p.getConfig().getString("xp-limit.timezone", "Asia/Dhaka"));
        this.firstDay = DayOfWeek.valueOf(this.p.getConfig().getString("xp-limit.week-start", "MONDAY").toUpperCase(Locale.ROOT));
        this.sources = YamlConfiguration.loadConfiguration((File)new File(this.p.pass.getDataFolder(), "expsources.yml"));
        if (this.sources.getDouble("settings.multiplier", 1.0) != 1.0) {
            throw new IllegalStateException("Native multiplier must stay 1; configured reward values are final earned XP");
        }
        this.p.pass.getExpSourceManager().disable();
    }

    Window window(Instant instant) {
        LocalDate localDate = instant.atZone(this.zone).toLocalDate();
        return switch (this.mode) {
            case "DAILY" -> new Window(localDate, localDate.plusDays(1L), this.daily, this.mode);
            case "WEEKLY" -> {
                LocalDate var5_5 = localDate.with(TemporalAdjusters.previousOrSame(this.firstDay));
                yield new Window(var5_5, var5_5.plusDays(7L), this.weekly, this.mode);
            }
            default -> new Window(localDate, localDate.plusDays(1L), Long.MAX_VALUE, this.mode);
        };
    }

    long used(Connection connection, UUID uUID, Window window) throws SQLException {
        try (PreparedStatement preparedStatement = connection.prepareStatement("SELECT COALESCE(SUM(xp),0) FROM bms_bp_earned_daily WHERE uuid=? AND day>=? AND day<?");){
            long l;
            block12: {
                preparedStatement.setString(1, uUID.toString());
                preparedStatement.setString(2, window.from.toString());
                preparedStatement.setString(3, window.until.toString());
                ResultSet resultSet = preparedStatement.executeQuery();
                try {
                    long l2 = l = resultSet.next() ? resultSet.getLong(1) : 0L;
                    if (resultSet == null) break block12;
                }
                catch (Throwable throwable) {
                    if (resultSet != null) {
                        try {
                            resultSet.close();
                        }
                        catch (Throwable throwable2) {
                            throwable.addSuppressed(throwable2);
                        }
                    }
                    throw throwable;
                }
                resultSet.close();
            }
            return l;
        }
    }

    static int allowance(int n, long l, long l2) {
        return (int)Math.min((long)n, Math.max(0L, l2 - l));
    }

    boolean eligible(Player player) {
        if (!this.p.passActive() || !this.p.survival(player)) {
            return false;
        }
        if (!this.sources.getBoolean("enabled", true)) {
            return false;
        }
        String string = this.sources.getString("settings.permission", "none");
        if (!(string.equalsIgnoreCase("none") || string.isBlank() || player.hasPermission(string))) {
            return false;
        }
        List list = this.sources.getStringList("settings.worlds");
        return list.isEmpty() || list.contains(player.getWorld().getName());
    }

    void reward(Player player, int n) {
        if (n <= 0 || !this.eligible(player)) {
            return;
        }
        String string = player.getName();
        String string2 = this.p.season();
        String string3 = this.p.pass.getDatabaseManager().getTable();
        UUID uUID = player.getUniqueId();
        Instant instant = Instant.now();
        Window window = this.window(instant);
        LocalDate localDate = instant.atZone(this.zone).toLocalDate();
        ArrayList<Integer> arrayList = new ArrayList<Integer>(this.p.curve());
        try {
            this.submit.invoke((Object)this.p.pass.getDatabaseManager(), string, () -> {
                try {
                    if (!this.p.season().equals(string2) || !this.p.pass.getDatabaseManager().getTable().equals(string3)) {
                        return;
                    }
                    int[] nArray = this.apply(uUID, string, string3, string2, localDate, window, arrayList, n);
                    if (nArray[0] > 0) {
                        this.cache.invoke(null, player, nArray[1], nArray[2]);
                        this.notify.invoke((Object)this.p.pass.getDatabaseManager(), string, nArray[0], this.sources.getBoolean("settings.notify", true), nArray[3] != nArray[1], nArray[1]);
                    }
                }
                catch (Exception exception) {
                    this.p.getLogger().severe("Earned XP transaction failed for " + string + ": " + String.valueOf(exception));
                }
            }, false);
        }
        catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /*
     * Enabled aggressive block sorting
     * Enabled unnecessary exception pruning
     * Enabled aggressive exception aggregation
     */
    int[] apply(UUID uUID, String string, String string2, String string3, LocalDate localDate, Window window, List<Integer> list, int n) throws SQLException {
        if (!string2.matches("[A-Za-z_][A-Za-z0-9_]{0,63}")) {
            throw new IllegalStateException("Unsafe progress table");
        }
        EarnedXP earnedXP = this;
        synchronized (earnedXP) {
            try (Connection connection = this.db.getConnection();){
                int n2;
                int n3;
                int n4;
                int n5;
                block73: {
                    Object object;
                    try (Statement statement = connection.createStatement();){
                        statement.execute("PRAGMA busy_timeout=5000");
                        statement.execute("BEGIN IMMEDIATE");
                    }
                    try {
                        n5 = 1;
                        n4 = 0;
                        try (PreparedStatement preparedStatement = connection.prepareStatement("SELECT Livello,Esperienza FROM " + string2 + " WHERE Nome=?");){
                            preparedStatement.setString(1, string);
                            object = preparedStatement.executeQuery();
                            try {
                                if (object.next()) {
                                    n5 = object.getInt(1);
                                    n4 = object.getInt(2);
                                }
                            }
                            finally {
                                if (object != null) {
                                    object.close();
                                }
                            }
                        }
                        n3 = n5;
                        if (n5 < 100) break block73;
                        object = connection.createStatement();
                        try {
                            object.execute("ROLLBACK");
                        }
                        finally {
                            if (object != null) {
                                object.close();
                            }
                        }
                        object = new int[]{0, n5, n4, n3};
                    }
                    catch (Exception exception) {
                        try (Statement statement = connection.createStatement();){
                            statement.execute("ROLLBACK");
                            throw exception;
                        }
                    }
                    return object;
                }
                int n6 = EarnedXP.allowance(n, this.used(connection, uUID, window), window.limit);
                if (n6 <= 0) {
                    try (Object object = connection.createStatement();){
                        object.execute("ROLLBACK");
                    }
                    object = new int[]{0, n5, n4, n3};
                    return object;
                }
                for (n2 = n4 + n6; n5 < 100 && n2 >= list.get(n5 - 1); n2 -= list.get(n5 - 1).intValue(), ++n5) {
                }
                n2 = Math.min(n2, list.get(99));
                try (Object object = connection.prepareStatement("INSERT INTO " + string2 + " (Nome,Livello,Esperienza) VALUES (?,?,?) ON CONFLICT(Nome) DO UPDATE SET Livello=excluded.Livello,Esperienza=excluded.Esperienza");){
                    object.setString(1, string);
                    object.setInt(2, n5);
                    object.setInt(3, n2);
                    object.executeUpdate();
                }
                object = connection.prepareStatement("INSERT INTO bms_bp_earned_daily (uuid,day,pass_id,xp) VALUES (?,?,?,?) ON CONFLICT(uuid,day,pass_id) DO UPDATE SET xp=xp+excluded.xp");
                try {
                    object.setString(1, uUID.toString());
                    object.setString(2, localDate.toString());
                    object.setString(3, string3);
                    object.setInt(4, n6);
                    object.executeUpdate();
                }
                finally {
                    if (object != null) {
                        object.close();
                    }
                }
                object = connection.createStatement();
                try {
                    object.execute("COMMIT");
                }
                finally {
                    if (object != null) {
                        object.close();
                    }
                }
                object = new int[]{n6, n5, n2, n3};
                return object;
            }
        }
    }

    String status(UUID uUID) {
        String string;
        block8: {
            Window window = this.window(Instant.now());
            Connection connection = this.db.getConnection();
            try {
                long l = this.used(connection, uUID, window);
                string = window.mode + ": " + l + " / " + String.valueOf(window.limit == Long.MAX_VALUE ? "unlimited" : Long.valueOf(window.limit)) + " earned XP; resets " + String.valueOf(window.until.atStartOfDay(this.zone));
                if (connection == null) break block8;
            }
            catch (Throwable throwable) {
                try {
                    if (connection != null) {
                        try {
                            connection.close();
                        }
                        catch (Throwable throwable2) {
                            throwable.addSuppressed(throwable2);
                        }
                    }
                    throw throwable;
                }
                catch (SQLException sQLException) {
                    throw new IllegalStateException(sQLException);
                }
            }
            connection.close();
        }
        return string;
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void guardDeath(EntityDeathEvent entityDeathEvent) {
        this.p.pass.getExpSourceManager().disable();
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=false)
    public void guardBreak(BlockBreakEvent blockBreakEvent) {
        this.p.pass.getExpSourceManager().disable();
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=false)
    public void guardPlace(BlockPlaceEvent blockPlaceEvent) {
        this.p.pass.getExpSourceManager().disable();
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=false)
    public void guardFish(PlayerFishEvent playerFishEvent) {
        this.p.pass.getExpSourceManager().disable();
    }

    @EventHandler(priority=EventPriority.LOWEST, ignoreCancelled=false)
    public void guardCraft(CraftItemEvent craftItemEvent) {
        this.p.pass.getExpSourceManager().disable();
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void death(EntityDeathEvent entityDeathEvent) {
        Player player = entityDeathEvent.getEntity().getKiller();
        if (player == null || entityDeathEvent.getEntity() instanceof Player || !this.p.getConfig().getBoolean("earned-sources.mobs", true)) {
            return;
        }
        if (this.sources.getBoolean("settings.anti-farm.ignore-spawner-mobs", true) && entityDeathEvent.getEntity().getEntitySpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER) {
            return;
        }
        this.reward(player, this.sources.getInt("sources.mob-kill.entities." + entityDeathEvent.getEntityType().name(), this.sources.getInt("sources.mob-kill.default-exp", 0)));
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void move(PlayerMoveEvent playerMoveEvent) {
        if (playerMoveEvent.getTo() != null && (playerMoveEvent.getFrom().getBlockX() != playerMoveEvent.getTo().getBlockX() || playerMoveEvent.getFrom().getBlockY() != playerMoveEvent.getTo().getBlockY() || playerMoveEvent.getFrom().getBlockZ() != playerMoveEvent.getTo().getBlockZ())) {
            this.moved.add(playerMoveEvent.getPlayer().getUniqueId());
        }
    }

    void tick() {
        this.p.pass.getExpSourceManager().disable();
        long l = System.currentTimeMillis();
        long l2 = (long)Math.max(60, this.sources.getInt("sources.playtime.interval", 300)) * 1000L;
        HashSet<UUID> hashSet = new HashSet<UUID>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uUID2 = player.getUniqueId();
            hashSet.add(uUID2);
            long l3 = this.due.computeIfAbsent(uUID2, uUID -> l + l2);
            if (l < l3) continue;
            this.due.put(uUID2, l + l2);
            boolean bl = this.moved.remove(uUID2);
            if (!this.p.getConfig().getBoolean("earned-sources.playtime", true) || this.sources.getBoolean("sources.playtime.require-movement", true) && !bl) continue;
            this.reward(player, this.sources.getInt("sources.playtime.exp", 2));
        }
        this.due.keySet().retainAll(hashSet);
        this.moved.retainAll(hashSet);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    int test() throws Exception {
        Object object;
        Object object2;
        Object object3;
        int n = 0;
        if (EarnedXP.allowance(100, 59995L, 60000L) != 5 || EarnedXP.allowance(20, 60000L, 60000L) != 0) {
            throw new IllegalStateException("Limit boundary");
        }
        n += 2;
        String string = this.mode;
        try {
            this.mode = "WEEKLY";
            object3 = this.window(Instant.parse("2026-12-06T18:00:00Z"));
            if (!((Window)object3).from.equals(LocalDate.parse("2026-12-07"))) {
                throw new IllegalStateException("Dhaka Monday boundary");
            }
            ++n;
            this.mode = "DAILY";
            if (!this.window((Instant)Instant.parse((CharSequence)"2026-12-06T18:00:00Z")).from.equals(LocalDate.parse("2026-12-07"))) {
                throw new IllegalStateException("Dhaka daily reset");
            }
            ++n;
        }
        finally {
            this.mode = string;
        }
        object3 = UUID.randomUUID();
        String string2 = "BMSBP_CapTest";
        String string3 = this.p.pass.getDatabaseManager().getTable();
        LocalDate localDate = LocalDate.parse("2098-01-01");
        Window window = new Window(localDate, localDate.plusDays(7L), 10L, "WEEKLY");
        try {
            object2 = this.apply((UUID)object3, string2, string3, "test", localDate, window, this.p.curve(), 8);
            object = this.apply((UUID)object3, string2, string3, "test", localDate, window, this.p.curve(), 8);
            int[] nArray = this.apply((UUID)object3, string2, string3, "test", localDate, window, this.p.curve(), 8);
            if (object2[0] != 8 || object[0] != 2 || nArray[0] != 0) {
                throw new IllegalStateException("Persistent cap transaction");
            }
            n += 3;
            Window window2 = new Window(localDate, localDate.plusDays(1L), 9L, "DAILY");
            if (this.apply((UUID)object3, string2, string3, "test", localDate, window2, this.p.curve(), 8)[0] != 0) {
                throw new IllegalStateException("Mode change reset allowance");
            }
            ++n;
            try (Connection connection = this.db.getConnection();){
                if (this.used(connection, (UUID)object3, window) != 10L) {
                    throw new IllegalStateException("Persistent sum");
                }
            }
            ++n;
        }
        catch (Throwable throwable) {
            PreparedStatement preparedStatement;
            try (Connection connection = this.db.getConnection();){
                preparedStatement = connection.prepareStatement("DELETE FROM " + string3 + " WHERE Nome=?");
                try {
                    preparedStatement.setString(1, string2);
                    preparedStatement.executeUpdate();
                }
                finally {
                    if (preparedStatement != null) {
                        preparedStatement.close();
                    }
                }
            }
            connection = this.db.getConnection();
            try {
                preparedStatement = connection.prepareStatement("DELETE FROM bms_bp_earned_daily WHERE uuid=?");
                try {
                    preparedStatement.setString(1, ((UUID)object3).toString());
                    preparedStatement.executeUpdate();
                }
                finally {
                    if (preparedStatement != null) {
                        preparedStatement.close();
                    }
                }
            }
            finally {
                if (connection != null) {
                    connection.close();
                }
            }
            throw throwable;
        }
        object2 = this.db.getConnection();
        try {
            object = object2.prepareStatement("DELETE FROM " + string3 + " WHERE Nome=?");
            try {
                object.setString(1, string2);
                object.executeUpdate();
            }
            finally {
                if (object != null) {
                    object.close();
                }
            }
        }
        finally {
            if (object2 != null) {
                object2.close();
            }
        }
        object2 = this.db.getConnection();
        try {
            object = object2.prepareStatement("DELETE FROM bms_bp_earned_daily WHERE uuid=?");
            try {
                object.setString(1, ((UUID)object3).toString());
                object.executeUpdate();
            }
            finally {
                if (object != null) {
                    object.close();
                }
            }
        }
        finally {
            if (object2 != null) {
                object2.close();
            }
        }
        return n;
    }

    record Window(LocalDate from, LocalDate until, long limit, String mode) {
    }
}

