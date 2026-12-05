/*
 * Decompiled with CFR 0.152.
 */
package bms.battlepass;

import bms.battlepass.BMSBattlePass;
import bms.battlepass.EarnedXP;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

final class BPExpansion
extends PlaceholderExpansion {
    final BMSBattlePass p;

    BPExpansion(BMSBattlePass bMSBattlePass) {
        this.p = bMSBattlePass;
    }

    public String getIdentifier() {
        return "bmsbp";
    }

    public String getAuthor() {
        return "BMS";
    }

    public String getVersion() {
        return "2.1.2";
    }

    public boolean persist() {
        return true;
    }

    public String onRequest(OfflinePlayer offlinePlayer, String string) {
        try {
            String string2;
            EarnedXP.Window window = this.p.earned.window(Instant.now());
            switch (string) {
                case "limit_mode": {
                    String string3;
                    string2 = string3 = window.mode();
                    break;
                }
                case "limit_max": {
                    String string4;
                    string2 = string4 = window.limit() == Long.MAX_VALUE ? "Unlimited" : String.format(Locale.US, "%,d", window.limit());
                    break;
                }
                case "limit_reset": {
                    String string5;
                    string2 = string5 = window.until().atStartOfDay(this.p.earned.zone).toString();
                    break;
                }
                case "limit_used": 
                case "limit_remaining": {
                    if (offlinePlayer == null) {
                        String string6;
                        string2 = string6 = "0";
                        break;
                    }
                    Connection connection = this.p.earned.db.getConnection();
                    long l = this.p.earned.used(connection, offlinePlayer.getUniqueId(), window);
                    if (string.equals("limit_remaining") && window.limit() == Long.MAX_VALUE) {
                        String string7 = "Unlimited";
                        string2 = string7;
                        break;
                    }
                    String string8 = String.format(Locale.US, "%,d", string.equals("limit_used") ? l : Math.max(0L, window.limit() - l));
                    string2 = string8;
                    break;
                    finally {
                        if (connection != null) {
                            connection.close();
                        }
                    }
                }
                case "pass_end": {
                    String string9;
                    string2 = string9 = this.p.calendar.fullSeason() ? "Until server reset" : this.p.calendar.end.atZone(ZoneId.of("Asia/Dhaka")).toString();
                    break;
                }
                case "pass_id": {
                    String string10;
                    string2 = string10 = this.p.season();
                    break;
                }
                case "next_level_price": {
                    String string11;
                    string2 = string11 = offlinePlayer == null || offlinePlayer.getName() == null ? "0" : Integer.toString(this.p.levelPrice(this.p.pass.getDatabaseManager().getLvl(offlinePlayer.getName())));
                    break;
                }
                case "xp_price_per_100": {
                    String string12;
                    string2 = string12 = Integer.toString(this.p.getConfig().getInt("prices.level-up-shards-per-100-xp", 5));
                    break;
                }
                case "pass_days_remaining": {
                    String string13;
                    string2 = string13 = this.p.calendar.fullSeason() ? "Full Season" : Long.toString(Math.max(0L, (Duration.between(Instant.now(), this.p.calendar.end).getSeconds() + 86399L) / 86400L));
                    break;
                }
                default: {
                    String string14;
                    string2 = string14 = null;
                }
            }
            return string2;
        }
        catch (Exception exception) {
            return "Unavailable";
        }
    }
}

