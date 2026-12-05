/*
 * Decompiled with CFR 0.152.
 */
package bms.battlepass;

import anotherlevel.a;
import bms.battlepass.BMSBattlePass;
import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

final class PassCalendar {
    final BMSBattlePass p;
    volatile boolean transitioning;
    Instant start;
    Instant end;
    String id;

    PassCalendar(BMSBattlePass bMSBattlePass) {
        this.p = bMSBattlePass;
        this.reload();
        Bukkit.getScheduler().runTaskTimer((Plugin)bMSBattlePass, this::tick, 100L, 100L);
    }

    void reload() {
        this.id = this.p.getConfig().getString("season-id");
        this.start = Instant.parse(this.p.getConfig().getString("pass.start"));
        this.end = Instant.parse(this.p.getConfig().getString("pass.end"));
        if (!this.end.isAfter(this.start)) {
            throw new IllegalArgumentException("pass.end must follow pass.start");
        }
        this.ensureNative();
    }

    void ensureNative() {
        String string = this.p.getConfig().getString("pass.active-file", a.getInstance().getBattlepassFileName());
        String string2 = this.p.getConfig().getString("pass.progress-table", this.p.pass.getDatabaseManager().getTable());
        if (!string.matches("[A-Za-z0-9_-]+\\.yml") || !new File(this.p.pass.getDataFolder(), "BattlePass/" + string).isFile()) {
            throw new IllegalStateException("Configured pass.active-file does not exist");
        }
        if (string.equals(a.getInstance().getBattlepassFileName()) && string2.equals(this.p.pass.getDatabaseManager().getTable())) {
            this.transitioning = false;
            return;
        }
        this.transitioning = true;
        a.getInstance().setActiveBattlePass(string);
        int[] nArray = new int[]{0};
        BukkitTask[] bukkitTaskArray = new BukkitTask[]{null};
        bukkitTaskArray[0] = Bukkit.getScheduler().runTaskTimer((Plugin)this.p, () -> {
            if (string.equals(a.getInstance().getBattlepassFileName()) && this.p.pass.getDatabaseManager().getTable().equals(string2)) {
                this.transitioning = false;
                for (Player player : Bukkit.getOnlinePlayers()) {
                    this.p.syncMarker(player);
                    if (this.p.choices == null) continue;
                    this.p.choices.sync(player);
                }
                this.p.getLogger().info("Battle Pass active: " + this.id);
                bukkitTaskArray[0].cancel();
            } else {
                nArray[0] = nArray[0] + 1;
                if (nArray[0] > 100) {
                    this.p.getLogger().severe("Pass table switch did not complete; earned XP remains paused");
                    bukkitTaskArray[0].cancel();
                }
            }
        }, 1L, 2L);
    }

    boolean fullSeason() {
        return this.p.getConfig().getString("pass.mode", "TIMED").equalsIgnoreCase("SEASON");
    }

    static boolean withinWindow(Instant instant, Instant instant2, Instant instant3, boolean bl) {
        return !instant.isBefore(instant2) && (bl || instant.isBefore(instant3));
    }

    boolean active() {
        return !this.transitioning && PassCalendar.withinWindow(Instant.now(), this.start, this.end, this.fullSeason());
    }

    void tick() {
        if (!this.fullSeason() && !this.transitioning && !Instant.now().isBefore(this.end) && this.p.getConfig().getBoolean("pass.auto-advance", true)) {
            try {
                this.advance();
            }
            catch (Exception exception) {
                this.transitioning = true;
                this.p.getLogger().severe("Monthly pass rollover blocked: " + String.valueOf(exception) + ". Earned XP paused until repaired.");
            }
        }
    }

    void advance() throws Exception {
        this.transitioning = true;
        int n = this.p.getConfig().getInt("pass.duration-days", 30);
        if (n < 1) {
            throw new IllegalStateException("Invalid pass duration");
        }
        Instant instant = this.start;
        while (!(instant = instant.plusSeconds((long)n * 86400L)).plusSeconds((long)n * 86400L).isAfter(Instant.now())) {
        }
        Instant instant2 = instant.plusSeconds((long)n * 86400L);
        String string = "bp_" + instant.atZone(ZoneId.of("Asia/Dhaka")).toLocalDate().toString().replace("-", "");
        String string2 = string + ".yml";
        File file = new File(this.p.pass.getDataFolder(), "BattlePass/" + a.getInstance().getBattlepassFileName());
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)file);
        yamlConfiguration.set("date.start-date", (Object)instant.toString());
        yamlConfiguration.set("date.end-date", (Object)instant2.minusMillis(1L).toString());
        yamlConfiguration.set("database.table", (Object)string);
        yamlConfiguration.set("switch-automatically.enabled", (Object)false);
        yamlConfiguration.save(new File(this.p.pass.getDataFolder(), "BattlePass/" + string2));
        this.p.getConfig().set("season-id", (Object)string);
        this.p.getConfig().set("pass.start", (Object)instant.toString());
        this.p.getConfig().set("pass.end", (Object)instant2.toString());
        this.p.getConfig().set("pass.active-file", (Object)string2);
        this.p.getConfig().set("pass.progress-table", (Object)string);
        this.p.saveConfig();
        this.reload();
        this.p.pass.getExpSourceManager().reload();
    }
}

