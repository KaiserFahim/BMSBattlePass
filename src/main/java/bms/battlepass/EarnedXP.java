package bms.battlepass;

import anotherlevel.r;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.configuration.file.YamlConfiguration;
import java.lang.reflect.*;
import java.sql.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import javax.sql.DataSource;

/** Serializes earned XP through the native player's task queue. Counter and progress commit together. */
final class EarnedXP implements Listener {
    final BMSBattlePass p; final DataSource db; final Method submit,cache,notify;
    final Map<UUID,Long> due=new HashMap<>();final Set<UUID> moved=new HashSet<>();
    YamlConfiguration sources;String mode;long weekly,daily;ZoneId zone;DayOfWeek firstDay;
    EarnedXP(BMSBattlePass p) throws Exception {
        this.p=p;Field field=r.class.getDeclaredField("hikari");field.setAccessible(true);db=(DataSource)field.get(p.pass.getDatabaseManager());
        submit=r.class.getDeclaredMethod("submit",String.class,Runnable.class,boolean.class);submit.setAccessible(true);
        cache=r.class.getDeclaredMethod("cacheProgress",Player.class,int.class,int.class);cache.setAccessible(true);
        notify=r.class.getDeclaredMethod("notifyProgress",String.class,int.class,boolean.class,boolean.class,int.class);notify.setAccessible(true);
        try(Connection c=db.getConnection();Statement s=c.createStatement()){s.executeUpdate("CREATE TABLE IF NOT EXISTS bms_bp_earned_daily (uuid TEXT NOT NULL, day TEXT NOT NULL, pass_id TEXT NOT NULL, xp INTEGER NOT NULL, PRIMARY KEY(uuid,day,pass_id))");}
        reload();Bukkit.getPluginManager().registerEvents(this,p);Bukkit.getScheduler().runTaskTimer(p,this::tick,20,20);
    }
    void reload(){mode=p.getConfig().getString("xp-limit.mode","WEEKLY").toUpperCase(Locale.ROOT);if(!List.of("WEEKLY","DAILY","NONE").contains(mode))throw new IllegalArgumentException("xp-limit.mode must be WEEKLY, DAILY or NONE");weekly=p.getConfig().getLong("xp-limit.weekly",60000);daily=p.getConfig().getLong("xp-limit.daily",8500);if(weekly<0||daily<0)throw new IllegalArgumentException("XP limits cannot be negative");zone=ZoneId.of(p.getConfig().getString("xp-limit.timezone","Asia/Dhaka"));firstDay=DayOfWeek.valueOf(p.getConfig().getString("xp-limit.week-start","MONDAY").toUpperCase(Locale.ROOT));sources=YamlConfiguration.loadConfiguration(new java.io.File(p.pass.getDataFolder(),"expsources.yml"));if(sources.getDouble("settings.multiplier",1)!=1)throw new IllegalStateException("Native multiplier must stay 1; configured reward values are final earned XP");p.pass.getExpSourceManager().disable();}
    record Window(LocalDate from,LocalDate until,long limit,String mode){}
    Window window(Instant now){LocalDate day=now.atZone(zone).toLocalDate();return switch(mode){case "DAILY"->new Window(day,day.plusDays(1),daily,mode);case "WEEKLY"->{LocalDate start=day.with(TemporalAdjusters.previousOrSame(firstDay));yield new Window(start,start.plusDays(7),weekly,mode);}default->new Window(day,day.plusDays(1),Long.MAX_VALUE,mode);};}
    long used(Connection c,UUID uuid,Window w) throws SQLException {try(var q=c.prepareStatement("SELECT COALESCE(SUM(xp),0) FROM bms_bp_earned_daily WHERE uuid=? AND day>=? AND day<?")){q.setString(1,uuid.toString());q.setString(2,w.from.toString());q.setString(3,w.until.toString());try(var rs=q.executeQuery()){return rs.next()?rs.getLong(1):0;}}}
    static int allowance(int requested,long used,long limit){return (int)Math.min(requested,Math.max(0,limit-used));}
    boolean eligible(Player player){if(!p.passActive()||!p.survival(player))return false;if(!sources.getBoolean("enabled",true))return false;String permission=sources.getString("settings.permission","none");if(!permission.equalsIgnoreCase("none")&&!permission.isBlank()&&!player.hasPermission(permission))return false;List<String> worlds=sources.getStringList("settings.worlds");return worlds.isEmpty()||worlds.contains(player.getWorld().getName());}
    void reward(Player player,int xp){if(xp<=0||!eligible(player))return;String name=player.getName(),passID=p.season(),table=p.pass.getDatabaseManager().getTable();UUID uuid=player.getUniqueId();Instant now=Instant.now();Window w=window(now);LocalDate day=now.atZone(zone).toLocalDate();List<Integer> curve=new ArrayList<>(p.curve());
        try{submit.invoke(p.pass.getDatabaseManager(),name,(Runnable)()->{try{if(!p.season().equals(passID)||!p.pass.getDatabaseManager().getTable().equals(table))return;int[] granted=apply(uuid,name,table,passID,day,w,curve,xp);if(granted[0]>0){cache.invoke(null,player,granted[1],granted[2]);notify.invoke(p.pass.getDatabaseManager(),name,granted[0],sources.getBoolean("settings.notify",true),granted[3]!=granted[1],granted[1]);}}catch(Exception e){p.getLogger().severe("Earned XP transaction failed for "+name+": "+e);}},false);}catch(Exception ex){throw new IllegalStateException(ex);}}
    int[] apply(UUID uuid,String name,String table,String passID,LocalDate day,Window w,List<Integer> curve,int xp) throws SQLException {
        if(!table.matches("[A-Za-z_][A-Za-z0-9_]{0,63}"))throw new IllegalStateException("Unsafe progress table");
        synchronized(this){try(Connection c=db.getConnection()){try(Statement s=c.createStatement()){s.execute("PRAGMA busy_timeout=5000");s.execute("BEGIN IMMEDIATE");}try{
            int level=1,progress=0;try(var q=c.prepareStatement("SELECT Livello,Esperienza FROM "+table+" WHERE Nome=?")){q.setString(1,name);try(var rs=q.executeQuery()){if(rs.next()){level=rs.getInt(1);progress=rs.getInt(2);}}}
            int previous=level;if(level>=100){try(Statement s=c.createStatement()){s.execute("ROLLBACK");}return new int[]{0,level,progress,previous};}
            int allowed=allowance(xp,used(c,uuid,w),w.limit);if(allowed<=0){try(Statement s=c.createStatement()){s.execute("ROLLBACK");}return new int[]{0,level,progress,previous};}
            int next=progress+allowed;while(level<100&&next>=curve.get(level-1)){next-=curve.get(level-1);level++;}next=Math.min(next,curve.get(99));
            try(var q=c.prepareStatement("INSERT INTO "+table+" (Nome,Livello,Esperienza) VALUES (?,?,?) ON CONFLICT(Nome) DO UPDATE SET Livello=excluded.Livello,Esperienza=excluded.Esperienza")){q.setString(1,name);q.setInt(2,level);q.setInt(3,next);q.executeUpdate();}
            try(var q=c.prepareStatement("INSERT INTO bms_bp_earned_daily (uuid,day,pass_id,xp) VALUES (?,?,?,?) ON CONFLICT(uuid,day,pass_id) DO UPDATE SET xp=xp+excluded.xp")){q.setString(1,uuid.toString());q.setString(2,day.toString());q.setString(3,passID);q.setInt(4,allowed);q.executeUpdate();}
            try(Statement s=c.createStatement()){s.execute("COMMIT");}return new int[]{allowed,level,next,previous};
        }catch(Exception ex){try(Statement s=c.createStatement()){s.execute("ROLLBACK");}throw ex;}}}
    }
    String status(UUID uuid){Window w=window(Instant.now());try(Connection c=db.getConnection()){long amount=used(c,uuid,w);return w.mode+": "+amount+" / "+(w.limit==Long.MAX_VALUE?"unlimited":w.limit)+" earned XP; resets "+w.until.atStartOfDay(zone);}catch(SQLException e){throw new IllegalStateException(e);}}
    @EventHandler(priority=EventPriority.LOWEST) public void guardDeath(EntityDeathEvent e){p.pass.getExpSourceManager().disable();}
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=false) public void guardBreak(org.bukkit.event.block.BlockBreakEvent e){p.pass.getExpSourceManager().disable();}
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=false) public void guardPlace(org.bukkit.event.block.BlockPlaceEvent e){p.pass.getExpSourceManager().disable();}
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=false) public void guardFish(org.bukkit.event.player.PlayerFishEvent e){p.pass.getExpSourceManager().disable();}
    @EventHandler(priority=EventPriority.LOWEST,ignoreCancelled=false) public void guardCraft(org.bukkit.event.inventory.CraftItemEvent e){p.pass.getExpSourceManager().disable();}
    @EventHandler(priority=EventPriority.MONITOR) public void death(EntityDeathEvent e){Player player=e.getEntity().getKiller();if(player==null||e.getEntity() instanceof Player||!p.getConfig().getBoolean("earned-sources.mobs",true))return;if(sources.getBoolean("settings.anti-farm.ignore-spawner-mobs",true)&&e.getEntity().getEntitySpawnReason()==org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.SPAWNER)return;reward(player,sources.getInt("sources.mob-kill.entities."+e.getEntityType().name(),sources.getInt("sources.mob-kill.default-exp",0)));}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void move(PlayerMoveEvent e){if(e.getTo()!=null&&(e.getFrom().getBlockX()!=e.getTo().getBlockX()||e.getFrom().getBlockY()!=e.getTo().getBlockY()||e.getFrom().getBlockZ()!=e.getTo().getBlockZ()))moved.add(e.getPlayer().getUniqueId());}
    void tick(){p.pass.getExpSourceManager().disable();long now=System.currentTimeMillis(),interval=Math.max(60,sources.getInt("sources.playtime.interval",300))*1000L;Set<UUID> online=new HashSet<>();for(Player player:Bukkit.getOnlinePlayers()){UUID id=player.getUniqueId();online.add(id);long next=due.computeIfAbsent(id,k->now+interval);if(now<next)continue;due.put(id,now+interval);boolean active=moved.remove(id);if(p.getConfig().getBoolean("earned-sources.playtime",true)&&(!sources.getBoolean("sources.playtime.require-movement",true)||active))reward(player,sources.getInt("sources.playtime.exp",2));}due.keySet().retainAll(online);moved.retainAll(online);}
    int test() throws Exception {int n=0;if(allowance(100,59995,60000)!=5||allowance(20,60000,60000)!=0)throw new IllegalStateException("Limit boundary");n+=2;String oldMode=mode;try{mode="WEEKLY";Window monday=window(Instant.parse("2026-12-06T18:00:00Z"));if(!monday.from.equals(LocalDate.parse("2026-12-07")))throw new IllegalStateException("Dhaka Monday boundary");n++;mode="DAILY";if(!window(Instant.parse("2026-12-06T18:00:00Z")).from.equals(LocalDate.parse("2026-12-07")))throw new IllegalStateException("Dhaka daily reset");n++;}finally{mode=oldMode;}
        UUID id=UUID.randomUUID();String name="BMSBP_CapTest";String table=p.pass.getDatabaseManager().getTable();LocalDate date=LocalDate.parse("2098-01-01");Window w=new Window(date,date.plusDays(7),10,"WEEKLY");try{int[] a=apply(id,name,table,"test",date,w,p.curve(),8),b=apply(id,name,table,"test",date,w,p.curve(),8),c=apply(id,name,table,"test",date,w,p.curve(),8);if(a[0]!=8||b[0]!=2||c[0]!=0)throw new IllegalStateException("Persistent cap transaction");n+=3;Window dailyW=new Window(date,date.plusDays(1),9,"DAILY");if(apply(id,name,table,"test",date,dailyW,p.curve(),8)[0]!=0)throw new IllegalStateException("Mode change reset allowance");n++;try(Connection conn=db.getConnection()){if(used(conn,id,w)!=10)throw new IllegalStateException("Persistent sum");}n++;}finally{try(Connection c=db.getConnection();var q=c.prepareStatement("DELETE FROM "+table+" WHERE Nome=?")){q.setString(1,name);q.executeUpdate();}try(Connection c=db.getConnection();var q=c.prepareStatement("DELETE FROM bms_bp_earned_daily WHERE uuid=?")){q.setString(1,id.toString());q.executeUpdate();}}return n;}
}
