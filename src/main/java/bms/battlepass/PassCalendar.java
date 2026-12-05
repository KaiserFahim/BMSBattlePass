package bms.battlepass;
import java.time.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;

/** Keeps an explicit 30-day pass window; new pass files/table preserve previous month history. */
final class PassCalendar {
    final BMSBattlePass p;volatile boolean transitioning;Instant start,end;String id;
    PassCalendar(BMSBattlePass p){this.p=p;reload();Bukkit.getScheduler().runTaskTimer(p,this::tick,100,100);}
    void reload(){id=p.getConfig().getString("season-id");start=Instant.parse(p.getConfig().getString("pass.start"));end=Instant.parse(p.getConfig().getString("pass.end"));if(!end.isAfter(start))throw new IllegalArgumentException("pass.end must follow pass.start");ensureNative();}
    void ensureNative(){String expected=p.getConfig().getString("pass.active-file",anotherlevel.a.getInstance().getBattlepassFileName()),table=p.getConfig().getString("pass.progress-table",p.pass.getDatabaseManager().getTable());if(!expected.matches("[A-Za-z0-9_-]+\\.yml")||!new File(p.pass.getDataFolder(),"BattlePass/"+expected).isFile())throw new IllegalStateException("Configured pass.active-file does not exist");if(expected.equals(anotherlevel.a.getInstance().getBattlepassFileName())&&table.equals(p.pass.getDatabaseManager().getTable())){transitioning=false;return;}transitioning=true;anotherlevel.a.getInstance().setActiveBattlePass(expected);final int[] waits={0};final org.bukkit.scheduler.BukkitTask[] job={null};job[0]=Bukkit.getScheduler().runTaskTimer(p,()->{if(expected.equals(anotherlevel.a.getInstance().getBattlepassFileName())&&p.pass.getDatabaseManager().getTable().equals(table)){transitioning=false;for(var player:Bukkit.getOnlinePlayers()){p.syncMarker(player);if(p.choices!=null)p.choices.sync(player);}p.getLogger().info("Battle Pass active: "+id);job[0].cancel();}else if(++waits[0]>100){p.getLogger().severe("Pass table switch did not complete; earned XP remains paused");job[0].cancel();}},1,2);}
    boolean fullSeason(){return p.getConfig().getString("pass.mode","TIMED").equalsIgnoreCase("SEASON");}
    static boolean withinWindow(Instant now,Instant start,Instant end,boolean season){return !now.isBefore(start)&&(season||now.isBefore(end));}
    boolean active(){return !transitioning&&withinWindow(Instant.now(),start,end,fullSeason());}
    void tick(){if(!fullSeason()&&!transitioning&&!Instant.now().isBefore(end)&&p.getConfig().getBoolean("pass.auto-advance",true))try{advance();}catch(Exception ex){transitioning=true;p.getLogger().severe("Monthly pass rollover blocked: "+ex+". Earned XP paused until repaired.");}}
    void advance() throws Exception {
        transitioning=true;int days=p.getConfig().getInt("pass.duration-days",30);if(days<1)throw new IllegalStateException("Invalid pass duration");Instant next=start;do{next=next.plusSeconds(days*86400L);}while(!next.plusSeconds(days*86400L).isAfter(Instant.now()));Instant nextEnd=next.plusSeconds(days*86400L);
        String newID="bp_"+next.atZone(ZoneId.of("Asia/Dhaka")).toLocalDate().toString().replace("-","");String filename=newID+".yml";
        File current=new File(p.pass.getDataFolder(),"BattlePass/"+anotherlevel.a.getInstance().getBattlepassFileName());var cfg=YamlConfiguration.loadConfiguration(current);cfg.set("date.start-date",next.toString());cfg.set("date.end-date",nextEnd.minusMillis(1).toString());cfg.set("database.table",newID);cfg.set("switch-automatically.enabled",false);cfg.save(new File(p.pass.getDataFolder(),"BattlePass/"+filename));
        // Persist desired file/table before activation. Startup recovers a crash between these steps.
        p.getConfig().set("season-id",newID);p.getConfig().set("pass.start",next.toString());p.getConfig().set("pass.end",nextEnd.toString());p.getConfig().set("pass.active-file",filename);p.getConfig().set("pass.progress-table",newID);p.saveConfig();reload();p.pass.getExpSourceManager().reload();
    }
}
