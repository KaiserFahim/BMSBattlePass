package bms.battlepass;

import anotherlevel.battlepass.Battlepass;
import anotherlevel.r;
import dev.lone.itemsadder.api.CustomBlock;
import dev.lone.itemsadder.api.Events.CustomBlockBreakEvent;
import dev.lone.itemsadder.api.Events.CustomBlockPlaceEvent;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.types.PermissionNode;
import net.momirealms.customcrops.api.event.CropBreakEvent;
import net.momirealms.customfishing.api.event.FishingResultEvent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.illustro.pixelprofile.PixelProfiler;
import org.illustro.pixelprofile.currency.CurrencyManager;
import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.lang.reflect.Field;

/** Local bridge for the installed AnotherLevelBattlePass 2.2.6. Rewards remain native. */
public final class BMSBattlePass extends JavaPlugin implements Listener, CommandExecutor {
    Battlepass pass; CurrencyManager wallet; YamlConfiguration ledger; File ledgerFile;
    NamespacedKey placedKey; final Map<String,Long> recent = new HashMap<>();
    EarnedXP earned;RewardChoices choices;PassCalendar calendar;
    net.luckperms.api.event.EventSubscription<?> premiumSubscription;
    BPExpansion expansion;
    final Map<UUID,long[]> harvestBudget = new HashMap<>();
    final Map<UUID,long[]> catchXP = new HashMap<>();
    final Map<UUID,String> markedSeason = new HashMap<>();
    static final String PREMIUM="al.battlepass.premium", ULTIMATE="bms.battlepass.ultimate";
    static final String TEST="BMSBP_Test";
    static final UUID TEST_UUID=UUID.nameUUIDFromBytes(("OfflinePlayer:"+TEST).getBytes(java.nio.charset.StandardCharsets.UTF_8));

    @Override public void onEnable(){
        saveDefaultConfig(); ledgerFile=new File(getDataFolder(),"deliveries.yml");
        ledger=YamlConfiguration.loadConfiguration(ledgerFile); placedKey=new NamespacedKey(this,"placed-ores");
        pass=(Battlepass)getServer().getPluginManager().getPlugin("AnotherLevelBattlepass");
        if(pass==null) { for(var plugin:getServer().getPluginManager().getPlugins()) if(plugin instanceof Battlepass bp)pass=bp; }
        if(pass==null)throw new IllegalStateException("AnotherLevelBattlePass not available");
        try {var pixel=(PixelProfiler)getServer().getPluginManager().getPlugin("PixelProfiler");
            Field field=PixelProfiler.class.getDeclaredField("currencyManager"); field.setAccessible(true);wallet=(CurrencyManager)field.get(pixel);
        }catch(Exception ex){throw new IllegalStateException("Cannot connect Shards wallet",ex);}
        getCommand("bmsbp").setExecutor(this);getCommand("bpchoices").setExecutor(this); getServer().getPluginManager().registerEvents(this,this);
        try{calendar=new PassCalendar(this);earned=new EarnedXP(this);choices=new RewardChoices(this);}catch(Exception ex){throw new IllegalStateException("Cannot start persistent Battle Pass rules",ex);}
        expansion=new BPExpansion(this);expansion.register();
        premiumSubscription=LuckPermsProvider.get().getEventBus().subscribe(this,net.luckperms.api.event.node.NodeAddEvent.class,event->{if(event.getTarget() instanceof User user&&event.getNode().getKey().equals(PREMIUM))Bukkit.getScheduler().runTask(this,()->boundPremium(user));});
        for(Player p:Bukkit.getOnlinePlayers())resume(p);
        Bukkit.getScheduler().runTaskTimer(this,()->{recent.entrySet().removeIf(e->System.currentTimeMillis()-e.getValue()>15000);catchXP.entrySet().removeIf(e->System.currentTimeMillis()-e.getValue()[0]>60000);},1200,1200);
        getLogger().info("Ready: season="+season()+", XP curve="+curve().subList(0,3)+", total-to-100="+prefix(100));
    }
    @Override public void onDisable(){if(expansion!=null)expansion.unregister();if(premiumSubscription!=null)premiumSubscription.close();if(choices!=null){LuckPermsProvider.get().getContextManager().unregisterCalculator(choices);choices.access.clear();}}
    String season(){String id=getConfig().getString("season-id","season-2026-12");if(!id.matches("[a-zA-Z0-9_-]{1,64}"))throw new IllegalStateException("Invalid season-id");return id;}
    boolean passActive(){return calendar!=null&&calendar.active();}
    List<Integer> curve(){return anotherlevel.J.getExpTable(anotherlevel.a.getInstance().getActiveExpTable());}
    long prefix(int level){long n=0;for(int l=1;l<level;l++)n+=curve().get(l-1);return n;}
    long total(String name){var s=pass.getDatabaseManager().loadProgress(name);return prefix(s.level())+s.exp();}
    void flush(String name){pass.getExpSourceManager().flush(name,true);var s=pass.getDatabaseManager().loadProgress(name);if(s.level()>0&&s.level()<100&&s.exp()>=curve().get(s.level()-1))try{var apply=r.class.getDeclaredMethod("applyExperience",String.class,int.class,boolean.class);var submit=r.class.getDeclaredMethod("submit",String.class,Runnable.class,boolean.class);apply.setAccessible(true);submit.setAccessible(true);submit.invoke(pass.getDatabaseManager(),name,(Runnable)()->{try{apply.invoke(pass.getDatabaseManager(),name,0,false);}catch(Exception ex){throw new IllegalStateException(ex);}},true);}catch(Exception ex){throw new IllegalStateException("Cannot normalize saved XP",ex);}}
    void saveLedger(){try{Files.createDirectories(getDataFolder().toPath());Path tmp=ledgerFile.toPath().resolveSibling("deliveries.yml.tmp");Files.writeString(tmp,ledger.saveToString());try{Files.move(tmp,ledgerFile.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,ledgerFile.toPath(),StandardCopyOption.REPLACE_EXISTING);}}catch(IOException e){throw new IllegalStateException("Cannot save delivery ledger",e);}}
    String root(String tx){return "orders."+tx;}
    String ultimateOrder(String name){var orders=ledger.getConfigurationSection("orders");if(orders==null)return null;for(String id:orders.getKeys(false)){String q=root(id);if(name.equalsIgnoreCase(ledger.getString(q+".name"))&&season().equals(ledger.getString(q+".season"))&&"ultimate".equals(ledger.getString(q+".product"))&&!"CANCELLED".equals(ledger.getString(q+".state")))return id;}return null;}
    String reserve(String name, UUID uuid,String product,int price,long target,String state){return reserve(name,uuid,product,price,target,state,null,0);}
    String reserve(String name, UUID uuid,String product,int price,long target,String state,String orderID,int amount){String tx=orderID==null?UUID.randomUUID().toString():UUID.nameUUIDFromBytes(("website:"+orderID).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(),q=root(tx);if(ledger.contains(q))return tx;ledger.set(q+".name",name);if(uuid!=null)ledger.set(q+".uuid",uuid.toString());ledger.set(q+".season",season());ledger.set(q+".product",product);ledger.set(q+".price",price);ledger.set(q+".target-total-xp",target);ledger.set(q+".state",state);ledger.set(q+".created",System.currentTimeMillis());if(orderID!=null)ledger.set(q+".website-order",orderID);ledger.set(q+".xp-amount",amount);saveLedger();return tx;}
    void state(String tx,String state){ledger.set(root(tx)+".state",state);saveLedger();}
    void permission(User user,String permission,boolean value){for(var node:new ArrayList<>(user.getNodes()))if(node.getKey().equals(permission)&&node.getContexts().isEmpty())user.data().remove(node);var builder=PermissionNode.builder(permission).value(value);if(permission.equals(PREMIUM)&&value&&!calendar.fullSeason())builder.expiry(calendar.end);user.data().add(builder.build());LuckPermsProvider.get().getUserManager().saveUser(user).join();}
    void boundPremium(User user){if(calendar.fullSeason()){boolean updated=false;for(var node:new ArrayList<>(user.getNodes()))if(node.getKey().equals(PREMIUM)&&node.getValue()&&node.getContexts().isEmpty()&&node.hasExpiry()){String root="premium-before-full-season."+user.getUniqueId();if(!ledger.contains(root)){ledger.set(root+".expiry",node.getExpiry().toString());saveLedger();}user.data().remove(node);user.data().add(PermissionNode.builder(PREMIUM).value(true).build());updated=true;}if(updated)LuckPermsProvider.get().getUserManager().saveUser(user).join();return;}boolean changed=false;for(var node:new ArrayList<>(user.getNodes()))if(node.getKey().equals(PREMIUM)&&node.getValue()&&node.getContexts().isEmpty()&&(!node.hasExpiry()||node.getExpiry().isAfter(calendar.end))){String root="premium-before-monthly."+user.getUniqueId();if(!ledger.contains(root)){ledger.set(root+".permission",node.getKey());ledger.set(root+".expiry",node.hasExpiry()?node.getExpiry().toString():"permanent");saveLedger();}user.data().remove(node);user.data().add(PermissionNode.builder(PREMIUM).value(true).expiry(calendar.end).build());changed=true;}if(changed)LuckPermsProvider.get().getUserManager().saveUser(user).join();}
    void syncMarker(Player p){var u=LuckPermsProvider.get().getUserManager().getUser(p.getUniqueId());if(u==null)return;boundPremium(u);String tx=ultimateOrder(p.getName());boolean owned=tx!=null&&"DONE".equals(ledger.getString(root(tx)+".state"));permission(u,ULTIMATE,owned);markedSeason.put(p.getUniqueId(),season());}
    long target(String name,String product){flush(name);var s=pass.getDatabaseManager().loadProgress(name);int level=s.level();if(level<1||level>100)throw new IllegalStateException("Battle Pass profile is not loaded");if(product.equals("premium"))return total(name);int count=product.equals("ultimate")?30:1;return prefix(Math.min(100,level+count))+Math.min(s.exp(),curve().get(99));}
    void deliver(String tx,Player p){String q=root(tx),product=ledger.getString(q+".product"),name=p.getName();
        if(!season().equals(ledger.getString(q+".season")))throw new IllegalStateException("Pending order belongs to another season; admin review required");
        User user=LuckPermsProvider.get().getUserManager().getUser(p.getUniqueId());if(user==null)throw new IllegalStateException("Permissions are still loading");
        String status=ledger.getString(q+".state");if("DONE".equals(status))return;
        if("QUEUED".equals(status)){ledger.set(q+".uuid",p.getUniqueId().toString());ledger.set(q+".target-total-xp",product.equals("xp")?Math.min(prefix(100)+curve().get(99),total(name)+ledger.getInt(q+".xp-amount")):target(name,product));state(tx,"PAID");}
        if(!List.of("PAID","DELIVERING").contains(ledger.getString(q+".state")))throw new IllegalStateException("Payment requires admin review; not charging again");
        state(tx,"DELIVERING");
        if(List.of("premium","ultimate").contains(product))permission(user,PREMIUM,true);
        if(!product.equals("premium")){flush(name);long delta=ledger.getLong(q+".target-total-xp")-total(name);if(delta>0){pass.getDatabaseManager().addExperience(name,Math.toIntExact(delta),true,true);if(total(name)<ledger.getLong(q+".target-total-xp"))throw new IllegalStateException("XP save verification failed");}}
        if(product.equals("ultimate"))permission(user,ULTIMATE,true);
        state(tx,"DONE");p.sendMessage(ChatColor.GREEN+"Battle Pass "+product+" delivered. Level "+pass.getDatabaseManager().getLvl(name)+".");getLogger().info("DELIVERED "+product+" player="+name+" order="+tx);
    }
    boolean pending(String name){var section=ledger.getConfigurationSection("orders");if(section==null)return false;for(String id:section.getKeys(false)){String q=root(id);if(name.equalsIgnoreCase(ledger.getString(q+".name"))&&season().equals(ledger.getString(q+".season"))&&!List.of("DONE","CANCELLED").contains(ledger.getString(q+".state")))return true;}return false;}
    int levelPrice(int level){if(level<1||level>=100)return 0;int rate=getConfig().getInt("prices.level-up-shards-per-100-xp",5);if(rate<1)throw new IllegalStateException("XP price must be positive");return Math.toIntExact((curve().get(level-1)*(long)rate+99)/100);}
    int ultimatePrice(){int price=getConfig().getInt("prices.ultimate-shards",1000);if(price<1)throw new IllegalStateException("Ultimate price must be positive");return price;}
    void buy(Player p,String product){if(!passActive())throw new IllegalStateException("Battle Pass is not active");if(!List.of("premium","ultimate","level").contains(product))throw new IllegalArgumentException("Unknown product");if(pending(p.getName()))throw new IllegalStateException("A delivery is pending; reconnect or contact staff");
        if(!season().equals(markedSeason.get(p.getUniqueId())))syncMarker(p);
        if(product.equals("premium")&&p.hasPermission(PREMIUM))throw new IllegalStateException("You already have Premium");
        if(product.equals("ultimate")&&ultimateOrder(p.getName())!=null)throw new IllegalStateException("Ultimate already claimed this season");
        flush(p.getName());int level=pass.getDatabaseManager().getLvl(p.getName());if(level<1)throw new IllegalStateException("Battle Pass is still loading");if(product.equals("level")&&level>=100)throw new IllegalStateException("Maximum level reached");
        int price=product.equals("premium")?600:product.equals("ultimate")?ultimatePrice():levelPrice(level);
        if(!wallet.loaded(p.getUniqueId()))throw new IllegalStateException("Shards wallet is still loading");if(!wallet.has(p.getUniqueId(),"shard",price))throw new IllegalStateException("You need "+price+" Shards");
        String tx=reserve(p.getName(),p.getUniqueId(),product,price,target(p.getName(),product),"PREPARED");
        state(tx,"PAYING");if(!wallet.take(p,"shard",price,"battlepass",tx)){state(tx,"CANCELLED");throw new IllegalStateException("Insufficient Shards");}wallet.flush();state(tx,"PAID");deliver(tx,p);
    }
    void ultimate(CommandSender sender,String name){if(!passActive())throw new IllegalStateException("Battle Pass is not active");if(!name.matches("[A-Za-z0-9_.]{1,16}"))throw new IllegalArgumentException("Invalid player name");if(ultimateOrder(name)!=null)throw new IllegalStateException("Ultimate is already claimed or queued this pass");
        Player p=Bukkit.getPlayerExact(name);if(p!=null&&pending(p.getName()))throw new IllegalStateException("Existing delivery pending");
        String tx=reserve(p==null?name:p.getName(),p==null?null:p.getUniqueId(),"ultimate",0,p==null?0:target(p.getName(),"ultimate"),p==null?"QUEUED":"PAID");
        if(p!=null)deliver(tx,p);sender.sendMessage("BMSBP Ultimate "+(p==null?"QUEUED for next login":"DELIVERED")+" to "+name+"; no Shards charged; order="+tx);
    }
    void website(CommandSender sender,String name,String product,int amount,String orderID){if(!passActive())throw new IllegalStateException("Battle Pass is not active");if(!name.matches("[A-Za-z0-9_.]{1,16}"))throw new IllegalArgumentException("Invalid player name");if(orderID!=null&&!orderID.matches("[A-Za-z0-9_-]{1,80}"))throw new IllegalArgumentException("Order ID must be letters, numbers, underscore or hyphen");if(product.equals("xp")&&(amount<1||amount>10000000))throw new IllegalArgumentException("XP amount must be 1..10000000");Player player=Bukkit.getPlayerExact(name);if(player!=null)flush(player.getName());long target=player==null?0:product.equals("xp")?Math.min(prefix(100)+curve().get(99),total(player.getName())+amount):total(player.getName());String tx=reserve(player==null?name:player.getName(),player==null?null:player.getUniqueId(),product,0,target,player==null?"QUEUED":"PAID",orderID,amount);String q=root(tx);if(!ledger.getString(q+".name").equalsIgnoreCase(name)||!ledger.getString(q+".product").equals(product)||ledger.getInt(q+".xp-amount")!=amount)throw new IllegalArgumentException("Order ID is already used for a different delivery");if(player!=null)deliver(tx,player);sender.sendMessage("BMSBP WEBSITE "+product+" "+ledger.getString(q+".state")+" player="+name+" order="+tx+"; no Shards charged");}
    void resume(Player p){Bukkit.getScheduler().runTaskLater(this,()->{if(!p.isOnline())return;try{flush(p.getName());syncMarker(p);var s=ledger.getConfigurationSection("orders");if(s!=null)for(String tx:s.getKeys(false)){String q=root(tx),status=ledger.getString(q+".state");if(p.getName().equalsIgnoreCase(ledger.getString(q+".name"))&&season().equals(ledger.getString(q+".season"))&&List.of("QUEUED","PAID","DELIVERING").contains(status))deliver(tx,p);}}catch(Exception e){getLogger().warning("Delivery pending for "+p.getName()+": "+e.getMessage());p.sendMessage(ChatColor.YELLOW+"Battle Pass delivery pending: "+e.getMessage());}},40);}
    @EventHandler public void join(PlayerJoinEvent e){resume(e.getPlayer());}
    @EventHandler public void quit(PlayerQuitEvent e){harvestBudget.remove(e.getPlayer().getUniqueId());markedSeason.remove(e.getPlayer().getUniqueId());}
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){if(sender instanceof Player player&&(cmd.getName().equalsIgnoreCase("bpchoices")||(args.length==1&&args[0].equalsIgnoreCase("choices")))){choices.open(player);return true;}if(sender instanceof Player player&&args.length==1&&args[0].equalsIgnoreCase("limit")){player.sendMessage(earned.status(player.getUniqueId()));return true;}if(sender instanceof Player&&!sender.hasPermission("bms.battlepass.admin")){sender.sendMessage(ChatColor.RED+"Staff command. Use the Battle Pass shop.");return true;}
        try{if(args.length==2&&args[0].equalsIgnoreCase("ultimate")){ultimate(sender,args[1]);return true;}
            if(args.length>=2&&args[0].equalsIgnoreCase("premium")){website(sender,args[1],"premium",0,args.length>2?args[2]:null);return true;}
            if(args.length>=3&&args[0].equalsIgnoreCase("addexp")){website(sender,args[1],"xp",Integer.parseInt(args[2]),args.length>3?args[3]:null);return true;}
            if(args.length==3&&args[0].equalsIgnoreCase("buy")){Player p=Bukkit.getPlayerExact(args[1]);if(p==null)throw new IllegalStateException("Player must be online for a Shards purchase");try{buy(p,args[2].toLowerCase(Locale.ROOT));}catch(Exception ex){p.sendMessage(ChatColor.RED+ex.getMessage());throw ex;}return true;}
            if(args.length==2&&args[0].equalsIgnoreCase("status")){String name=args[1];sender.sendMessage("BMSBP "+name+": level="+pass.getDatabaseManager().getLvl(name)+", xp="+pass.getDatabaseManager().getExp(name)+", season="+season()+", ultimate="+ultimateOrder(name)+", pending="+pending(name));return true;}
            if(args.length>=2&&args[0].equalsIgnoreCase("xpset")){xpSet(sender,args);return true;}
            if(args.length==2&&args[0].equalsIgnoreCase("choices")){Player player=Bukkit.getPlayerExact(args[1]);if(player==null)throw new IllegalArgumentException("Player must be online");choices.open(player);return true;}
            if(args.length>=1&&args[0].equalsIgnoreCase("limit")){if(args.length==2){Player player=Bukkit.getPlayerExact(args[1]);if(player==null)throw new IllegalArgumentException("Player must be online");sender.sendMessage(earned.status(player.getUniqueId()));return true;}if(args.length==3){String mode=args[1].toUpperCase(Locale.ROOT);if(!List.of("WEEKLY","DAILY","NONE").contains(mode))throw new IllegalArgumentException("Mode must be WEEKLY, DAILY or NONE");int value=Integer.parseInt(args[2]);if(value<0)throw new IllegalArgumentException("Limit must be >= 0");Files.createDirectories(getDataFolder().toPath().resolve("config-backups"));Files.copy(new File(getDataFolder(),"config.yml").toPath(),getDataFolder().toPath().resolve("config-backups/"+System.currentTimeMillis()+"-limit.yml"));getConfig().set("xp-limit.mode",mode);if(!mode.equals("NONE"))getConfig().set("xp-limit."+mode.toLowerCase(Locale.ROOT),value);saveConfig();earned.reload();sender.sendMessage("Earned XP limit active: "+mode+" "+value+"; existing earning history preserved");return true;}}
            if(args.length==1&&args[0].equalsIgnoreCase("xprates")){sender.sendMessage("BMSBP XP mining="+getConfig().getBoolean("mining.enabled",true)+", normalfish="+getConfig().getInt("fishing.normal-xp",3)+", customfish="+getConfig().getInt("fishing.custom-xp",5)+", customcrop="+getConfig().getInt("farming.custom-xp",2)+", vanillacrop="+getConfig().getInt("farming.vanilla-xp",0));sender.sendMessage("Bridge playtime="+earned.sources.getInt("sources.playtime.exp")+" per "+earned.sources.getInt("sources.playtime.interval")+" seconds; native duplicate sources disabled; limit="+earned.mode+" "+(earned.mode.equals("WEEKLY")?earned.weekly:earned.daily));return true;}
            if(args.length==1&&args[0].equalsIgnoreCase("reload")){reloadConfig();calendar.reload();earned.reload();choices.reload();for(Player player:Bukkit.getOnlinePlayers()){syncMarker(player);choices.sync(player);}sender.sendMessage("BMSBP configuration reloaded; pass="+season());return true;}
            if(args.length==1&&args[0].equalsIgnoreCase("catalog")){choices.exportCatalog();sender.sendMessage("BMSBP catalog exported: "+choices.catalog.size()+" products; "+choices.entries().size()+" reward choice entries");for(var entry:choices.entries())sender.sendMessage("BMSBP ENTRY "+entry.key()+" eligible="+choices.products(entry).size());return true;}
            if(args.length==1&&args[0].equalsIgnoreCase("selftest")){if(sender instanceof Player)throw new IllegalStateException("Console only");selftest(sender);return true;}
            sender.sendMessage("bmsbp ultimate <player> | buy <online-player> <premium|ultimate|level> | status <player> | reload | selftest");
        }catch(Exception ex){sender.sendMessage(ChatColor.RED+"BMSBP FAILED: "+ex.getMessage());getLogger().warning("Command failed: "+ex.getMessage());}return true;
    }
    boolean survival(Player p){return p.getGameMode()==GameMode.SURVIVAL||p.getGameMode()==GameMode.ADVENTURE;}
    int vanilla(Block b){return getConfig().getBoolean("mining.enabled",true)?getConfig().getInt("mining.vanilla."+b.getType().name(),0):0;}
    int custom(String id){return getConfig().getBoolean("mining.enabled",true)?getConfig().getInt("mining.custom."+id.replace(':','/'),0):0;}
    int blockCode(Block b){return ((b.getX()&15)<<20)|((b.getZ()&15)<<16)|(b.getY()&65535);}
    boolean removePlaced(Block b){var data=b.getChunk().getPersistentDataContainer();int[] values=data.get(placedKey,PersistentDataType.INTEGER_ARRAY);if(values==null)return false;int code=blockCode(b);if(Arrays.stream(values).noneMatch(v->v==code))return false;int[] rest=Arrays.stream(values).filter(v->v!=code).toArray();if(rest.length==0)data.remove(placedKey);else data.set(placedKey,PersistentDataType.INTEGER_ARRAY,rest);return true;}
    void markPlaced(Block b){var data=b.getChunk().getPersistentDataContainer();int[] values=data.getOrDefault(placedKey,PersistentDataType.INTEGER_ARRAY,new int[0]);int code=blockCode(b);if(Arrays.stream(values).anyMatch(v->v==code))return;int[] next=Arrays.copyOf(values,values.length+1);next[values.length]=code;data.set(placedKey,PersistentDataType.INTEGER_ARRAY,next);}
    boolean once(String key){long now=System.currentTimeMillis();Long last=recent.put(key,now);return last==null||(!key.startsWith("fish:")&&now-last>500);}
    String location(Block b){return b.getWorld().getUID()+":"+b.getX()+":"+b.getY()+":"+b.getZ();}
    void reward(Player p,int xp){if(earned!=null)earned.reward(p,xp);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void place(BlockPlaceEvent e){if(vanilla(e.getBlock())>0)markPlaced(e.getBlock());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void customPlace(CustomBlockPlaceEvent e){if(custom(e.getNamespacedID())>0)markPlaced(e.getBlock());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void customBreak(CustomBlockBreakEvent e){int xp=custom(e.getNamespacedID());if(xp<=0)return;boolean placed=removePlaced(e.getBlock());if(!placed&&survival(e.getPlayer())&&e.getPlayer().getInventory().getItemInMainHand().getType().name().endsWith("PICKAXE")&&once("ore:"+location(e.getBlock())))reward(e.getPlayer(),xp);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void blockBreak(BlockBreakEvent e){Block b=e.getBlock();if(CustomBlock.byAlreadyPlaced(b)!=null)return;int xp=vanilla(b);if(xp>0){boolean placed=removePlaced(b);if(!placed&&e.isDropItems()&&!b.getDrops(e.getPlayer().getInventory().getItemInMainHand(),e.getPlayer()).isEmpty()&&once("ore:"+location(b)))reward(e.getPlayer(),xp);return;}
        if(b.getBlockData() instanceof Ageable age&&age.getAge()==age.getMaximumAge()&&getConfig().getStringList("farming.vanilla-crops").contains(b.getType().name()))harvest(e.getPlayer(),location(b),getConfig().getInt("farming.vanilla-xp",4));}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void piston(BlockPistonExtendEvent e){for(Block b:e.getBlocks()){Block dest=b.getRelative(e.getDirection());if(vanilla(b)>0||CustomBlock.byAlreadyPlaced(b)!=null)markPlaced(dest);}}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void pistonBack(BlockPistonRetractEvent e){for(Block b:e.getBlocks()){Block dest=b.getRelative(e.getDirection());if(vanilla(b)>0||CustomBlock.byAlreadyPlaced(b)!=null)markPlaced(dest);}}
    void harvest(Player p,String where,int xp){if(!survival(p)||!once("crop:"+where))return;long minute=System.currentTimeMillis()/60000;long[] used=harvestBudget.computeIfAbsent(p.getUniqueId(),k->new long[]{minute,0});if(used[0]!=minute){used[0]=minute;used[1]=0;}int grant=(int)Math.min(xp,Math.max(0,getConfig().getInt("farming.max-xp-per-minute",40)-used[1]));used[1]+=grant;reward(p,grant);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void crop(CropBreakEvent e){if(!(e.entityBreaker() instanceof Player p)||!e.reason().name().equals("BREAK"))return;var stage=e.cropConfig().stageByID(e.cropStageItemID());if(stage!=null&&stage.point()>=e.cropConfig().maxPoints())harvest(p,e.location().toString(),getConfig().getInt("farming.custom-xp",12));}
    int fishDelta(UUID hook,int xp){long[] state=catchXP.computeIfAbsent(hook,k->new long[]{System.currentTimeMillis(),0});int delta=(int)Math.max(0,xp-state[1]);state[1]=Math.max(state[1],xp);return delta;}
    void awardCatch(Player player,UUID hook,int xp){if(survival(player))reward(player,fishDelta(hook,xp));}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void fishing(FishingResultEvent e){if(e.getResult()==FishingResultEvent.Result.SUCCESS){boolean customFish=e.getLoot()!=null&&getConfig().getStringList("fishing.custom-fish-loot-ids").contains(e.getLoot().id());awardCatch(e.getPlayer(),e.getFishHook().getUniqueId(),getConfig().getInt(customFish?"fishing.custom-xp":"fishing.normal-xp",customFish?5:3));}}
    boolean isCustomFish(org.bukkit.inventory.ItemStack item){if(item==null||!item.hasItemMeta())return false;var meta=item.getItemMeta();if(meta.getPersistentDataContainer().getKeys().stream().anyMatch(k->k.getNamespace().contains("pyrofishing")||k.getNamespace().contains("customfishing")))return true;boolean fish=List.of(Material.COD,Material.SALMON,Material.TROPICAL_FISH,Material.PUFFERFISH).contains(item.getType());return fish&&(meta.hasDisplayName()||meta.hasCustomModelData());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void vanillaFish(PlayerFishEvent e){boolean approvedNative=Bukkit.getPluginManager().isPluginEnabled("BMSFishingMinigame")||!Bukkit.getPluginManager().isPluginEnabled("CustomFishing");if(approvedNative&&e.getState()==PlayerFishEvent.State.CAUGHT_FISH)Bukkit.getScheduler().runTask(this,()->{if(e.isCancelled()||!e.getPlayer().isOnline())return;boolean special=e.getCaught() instanceof org.bukkit.entity.Item item&&isCustomFish(item.getItemStack());awardCatch(e.getPlayer(),e.getHook().getUniqueId(),getConfig().getInt(special?"fishing.custom-xp":"fishing.normal-xp",special?5:3));});}
    void xpSet(CommandSender sender,String[] args) throws Exception {
        String kind=args[1].toLowerCase(Locale.ROOT);boolean nativeSource=kind.equals("mob")||kind.equals("playtime");
        File file=nativeSource?new File(pass.getDataFolder(),"expsources.yml"):new File(getDataFolder(),"config.yml");
        var settings=YamlConfiguration.loadConfiguration(file);String path;Object value;
        if(kind.equals("mining")){if(args.length!=3||!List.of("on","off").contains(args[2].toLowerCase(Locale.ROOT)))throw new IllegalArgumentException("bmsbp xpset mining on|off");path="mining.enabled";value=args[2].equalsIgnoreCase("on");}
        else {String raw;if(kind.equals("mob")){if(args.length!=4)throw new IllegalArgumentException("bmsbp xpset mob <ENTITY> <XP>");var entity=org.bukkit.entity.EntityType.valueOf(args[2].toUpperCase(Locale.ROOT));path="sources.mob-kill.entities."+entity.name();raw=args[3];}
            else {if(args.length!=3)throw new IllegalArgumentException("bmsbp xpset normalfish|customfish|customcrop|vanillacrop|playtime <XP>");path=switch(kind){case "normalfish"->"fishing.normal-xp";case "customfish"->"fishing.custom-xp";case "customcrop"->"farming.custom-xp";case "vanillacrop"->"farming.vanilla-xp";case "playtime"->"sources.playtime.exp";default->throw new IllegalArgumentException("Unknown XP setting");};raw=args[2];}
            int xp=Integer.parseInt(raw);if(xp<0||xp>100000)throw new IllegalArgumentException("XP must be 0..100000");value=xp;}
        Path dir=getDataFolder().toPath().resolve("config-backups");Files.createDirectories(dir);Files.copy(file.toPath(),dir.resolve(System.currentTimeMillis()+"-"+UUID.randomUUID()+"-"+file.getName()));
        settings.set(path,value);settings.save(file);if(nativeSource)pass.getExpSourceManager().reload();else reloadConfig();earned.reload();sender.sendMessage("BMSBP XP UPDATED "+kind+" "+path+"="+value+"; previous file backed up; active now");
    }
    void selftest(CommandSender sender) throws Exception {
        if(Bukkit.getPlayerExact(TEST)!=null)throw new IllegalStateException("Test profile is online");
        r db=pass.getDatabaseManager();Field f=r.class.getDeclaredField("hikari");f.setAccessible(true);var ds=(javax.sql.DataSource)f.get(db);
        try(Connection c=ds.getConnection();var st=c.prepareStatement("SELECT COUNT(*) FROM "+db.getTable()+" WHERE Nome=?")){st.setString(1,TEST);try(var rs=st.executeQuery()){if(rs.next()&&rs.getInt(1)>0)throw new IllegalStateException("Test row already exists; refusing overwrite");}}
        int checks=0;java.time.Instant probeStart=java.time.Instant.parse("2026-01-01T00:00:00Z"),probeEnd=probeStart.plusSeconds(86400);if(PassCalendar.withinWindow(probeStart.minusSeconds(1),probeStart,probeEnd,true)||!PassCalendar.withinWindow(probeEnd.plusSeconds(1),probeStart,probeEnd,true)||PassCalendar.withinWindow(probeEnd.plusSeconds(1),probeStart,probeEnd,false))throw new IllegalStateException("Season lifecycle boundaries");checks+=3;if(ultimatePrice()!=getConfig().getInt("prices.ultimate-shards",1000))throw new IllegalStateException("Ultimate price setting mismatch");checks++;sender.sendMessage("BMSBP ULTIMATE PRICE TEST PASS: "+ultimatePrice()+" Shards");sender.sendMessage("BMSBP SEASON TEST PASS: no timed expiry or auto rollover in season mode; future start remains gated");User testUser=null;java.util.Collection<net.luckperms.api.node.Node> oldNodes=null;
        try{for(int amount:new int[]{100,1000,10000,20400,1000000}){try(Connection c=ds.getConnection();var st=c.prepareStatement("INSERT INTO "+db.getTable()+" (Nome,Livello,Esperienza) VALUES (?,1,0)")){st.setString(1,TEST);st.executeUpdate();}
                db.addExperience(TEST,amount,false,true);int level=1,xp=amount;while(level<100&&xp>=curve().get(level-1)){xp-=curve().get(level-1);level++;}xp=Math.min(xp,curve().get(99));var got=db.loadProgress(TEST);if(got.level()!=level||got.exp()!=xp)throw new IllegalStateException("Carry test "+amount+" failed: "+got);
                sender.sendMessage("BMSBP TEST PASS native addExperience "+amount+" => level="+level+", xp="+xp);checks++;
                try(Connection c=ds.getConnection();var st=c.prepareStatement("DELETE FROM "+db.getTable()+" WHERE Nome=?")){st.setString(1,TEST);st.executeUpdate();}}
            if(prefix(100)!=203940)throw new IllegalStateException("Total XP mismatch");checks++;
            Block testBlock=Bukkit.getWorlds().getFirst().getSpawnLocation().getBlock().getRelative(0,-10,0);var tags=testBlock.getChunk().getPersistentDataContainer();int[] original=tags.get(placedKey,PersistentDataType.INTEGER_ARRAY);
            try{markPlaced(testBlock);markPlaced(testBlock);if(!removePlaced(testBlock)||removePlaced(testBlock))throw new IllegalStateException("Placed ore tracking failed");checks++;sender.sendMessage("BMSBP TEST PASS persistent chunk PDC placed-ore tracking; duplicate placement deduplicated; original data restored");}finally{if(original==null)tags.remove(placedKey);else tags.set(placedKey,PersistentDataType.INTEGER_ARRAY,original);}
            String fishTest="fish:"+UUID.randomUUID();if(!once(fishTest)||once(fishTest))throw new IllegalStateException("Catch dedup failed");recent.remove(fishTest);checks++;
            UUID hookTest=UUID.randomUUID();if(fishDelta(hookTest,3)!=3||fishDelta(hookTest,5)!=2||fishDelta(hookTest,5)!=0||fishDelta(hookTest,3)!=0)throw new IllegalStateException("Fishing split/dedup failed");catchXP.remove(hookTest);checks++;
            var plain=new org.bukkit.inventory.ItemStack(Material.COD);if(isCustomFish(plain))throw new IllegalStateException("Plain fish misclassified");var meta=plain.getItemMeta();meta.setDisplayName("Test Custom Fish");plain.setItemMeta(meta);if(!isCustomFish(plain))throw new IllegalStateException("Custom fish classification failed");checks++;
            long fullPrice=0;for(int l=1;l<100;l++)fullPrice+=levelPrice(l);if(getConfig().getInt("prices.level-up-shards-per-100-xp",5)==5&&(fullPrice!=10197||levelPrice(1)!=5||levelPrice(99)!=201))throw new IllegalStateException("XP price boundary mismatch");checks++;sender.sendMessage("BMSBP LEVEL PRICE TEST PASS: level1="+levelPrice(1)+", level99="+levelPrice(99)+", level1-to100="+fullPrice+" Shards");
            String q=reserve(TEST,null,"ultimate",0,0,"QUEUED");if(!q.equals(ultimateOrder(TEST)))throw new IllegalStateException("Queue dedup failed");checks++;
            state(q,"DONE");if(!q.equals(ultimateOrder(TEST)))throw new IllegalStateException("Done dedup failed");checks++;ledger.set(root(q),null);saveLedger();
            testUser=LuckPermsProvider.get().getUserManager().loadUser(TEST_UUID,TEST).join();oldNodes=new ArrayList<>(testUser.getNodes());
            Player fake=(Player)java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(),new Class<?>[]{Player.class},(proxy,method,args)->{
                return switch(method.getName()){case "getName"->TEST;case "getUniqueId"->TEST_UUID;case "isOnline"->true;case "toString"->TEST;case "hashCode"->TEST_UUID.hashCode();case "equals"->proxy==args[0];default->{Class<?> type=method.getReturnType();if(type==boolean.class)yield false;if(type==int.class)yield 0;if(type==long.class)yield 0L;yield null;}};});
            for(int start:new int[]{1,90}){
                try(Connection c=ds.getConnection();var st=c.prepareStatement("INSERT INTO "+db.getTable()+" (Nome,Livello,Esperienza) VALUES (?,?,123)")){st.setString(1,TEST);st.setInt(2,start);st.executeUpdate();}
                String order=reserve(TEST,TEST_UUID,"ultimate",0,target(TEST,"ultimate"),"PAID");deliver(order,fake);
                int expected=start==1?31:100; // Starting saved XP 123 normalizes level 1 to 2 before a 30-level boost.
                if(start==1)expected=32;
                if(db.getLvl(TEST)!=expected)throw new IllegalStateException("Ultimate target mismatch at "+start+": "+db.getLvl(TEST));
                long after=total(TEST);deliver(order,fake);if(total(TEST)!=after)throw new IllegalStateException("Repeated Ultimate added XP");
                if(testUser.getNodes().stream().noneMatch(n->n.getKey().equals(PREMIUM)&&n.getValue())||testUser.getNodes().stream().noneMatch(n->n.getKey().equals(ULTIMATE)&&n.getValue()))throw new IllegalStateException("Ultimate permission delivery failed");
                checks+=3;sender.sendMessage("BMSBP TEST PASS Ultimate start="+start+" savedXP=123 => level="+db.getLvl(TEST)+", xp="+db.getExp(TEST)+"; Premium and marker saved; retry gives no additional XP");
                ledger.set(root(order),null);saveLedger();try(Connection c=ds.getConnection();var st=c.prepareStatement("DELETE FROM "+db.getTable()+" WHERE Nome=?")){st.setString(1,TEST);st.executeUpdate();}
            }
            var orders=ledger.getConfigurationSection("orders");List<String> queued=new ArrayList<>();if(orders!=null)for(String order:orders.getKeys(false)){String qr=root(order);if(TEST.equals(ledger.getString(qr+".name"))&&"QUEUED".equals(ledger.getString(qr+".state"))&&List.of("premium","xp").contains(ledger.getString(qr+".product")))queued.add(order);}
            if(!queued.isEmpty()){try(Connection c=ds.getConnection();var st=c.prepareStatement("INSERT INTO "+db.getTable()+" (Nome,Livello,Esperienza) VALUES (?,1,0)")){st.setString(1,TEST);st.executeUpdate();}for(String order:queued)deliver(order,fake);long after=total(TEST);for(String order:queued)deliver(order,fake);if(total(TEST)!=after)throw new IllegalStateException("Website replay granted twice");if(queued.stream().anyMatch(order->!"DONE".equals(ledger.getString(root(order)+".state"))))throw new IllegalStateException("Queued website delivery not completed");try(Connection c=earned.db.getConnection()){if(earned.used(c,TEST_UUID,earned.window(java.time.Instant.now()))!=0)throw new IllegalStateException("Paid delivery consumed earned allowance");}sender.sendMessage("BMSBP WEBSITE TEST PASS persisted offline orders="+queued.size()+"; replay idempotent; earned cap untouched");checks+=3;try(Connection c=ds.getConnection();var st=c.prepareStatement("DELETE FROM "+db.getTable()+" WHERE Nome=?")){st.setString(1,TEST);st.executeUpdate();}}
            int capChecks=earned.test();checks+=capChecks;sender.sendMessage("BMSBP EARNED CAP TEST PASS checks="+capChecks);int choiceChecks=choices.test();checks+=choiceChecks;sender.sendMessage("BMSBP CHOICE TEST PASS checks="+choiceChecks);sender.sendMessage("BMSBP SELFTEST PASS checks="+checks+"; total XP=203940; earned XP cap and choice boundaries verified; all paid levels="+fullPrice+" Shards; no real player changed");
        }finally{if(testUser!=null&&oldNodes!=null){testUser.data().clear();for(var n:oldNodes)testUser.data().add(n);LuckPermsProvider.get().getUserManager().saveUser(testUser).join();LuckPermsProvider.get().getUserManager().cleanupUser(testUser);}var orders=ledger.getConfigurationSection("orders");if(orders!=null)for(String id:new ArrayList<>(orders.getKeys(false)))if(TEST.equals(ledger.getString(root(id)+".name")))ledger.set(root(id),null);saveLedger();try(Connection c=ds.getConnection();var st=c.prepareStatement("DELETE FROM "+db.getTable()+" WHERE Nome=?")){st.setString(1,TEST);st.executeUpdate();}}
    }
}

