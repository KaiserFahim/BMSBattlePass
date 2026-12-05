package bms.battlepass;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import java.time.*;
final class BPExpansion extends PlaceholderExpansion {
    final BMSBattlePass p;BPExpansion(BMSBattlePass p){this.p=p;}
    public String getIdentifier(){return "bmsbp";}public String getAuthor(){return "BMS";}public String getVersion(){return "2.1.2";}public boolean persist(){return true;}
    @Override public String onRequest(OfflinePlayer player,String key){try{var w=p.earned.window(Instant.now());return switch(key){case "limit_mode"->w.mode();case "limit_max"->w.limit()==Long.MAX_VALUE?"Unlimited":String.format(java.util.Locale.US,"%,d",w.limit());case "limit_reset"->w.until().atStartOfDay(p.earned.zone).toString();case "limit_used","limit_remaining"->{if(player==null)yield "0";try(var c=p.earned.db.getConnection()){long used=p.earned.used(c,player.getUniqueId(),w);if(key.equals("limit_remaining")&&w.limit()==Long.MAX_VALUE)yield "Unlimited";yield String.format(java.util.Locale.US,"%,d",key.equals("limit_used")?used:Math.max(0,w.limit()-used));}}case "pass_end"->p.calendar.fullSeason()?"Until server reset":p.calendar.end.atZone(ZoneId.of("Asia/Dhaka")).toString();case "pass_id"->p.season();case "next_level_price"->player==null||player.getName()==null?"0":Integer.toString(p.levelPrice(p.pass.getDatabaseManager().getLvl(player.getName())));case "xp_price_per_100"->Integer.toString(p.getConfig().getInt("prices.level-up-shards-per-100-xp",5));case "pass_days_remaining"->p.calendar.fullSeason()?"Full Season":Long.toString(Math.max(0,(Duration.between(Instant.now(),p.calendar.end).getSeconds()+86399)/86400));default->null;};}catch(Exception e){return "Unavailable";}}
}
