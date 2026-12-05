/*
 * Decompiled with CFR 0.152.
 */
package bms.battlepass;

import anotherlevel.J;
import anotherlevel.a;
import anotherlevel.battlepass.Battlepass;
import anotherlevel.r;
import bms.battlepass.BPExpansion;
import bms.battlepass.EarnedXP;
import bms.battlepass.PassCalendar;
import bms.battlepass.RewardChoices;
import dev.lone.itemsadder.api.CustomBlock;
import dev.lone.itemsadder.api.Events.CustomBlockBreakEvent;
import dev.lone.itemsadder.api.Events.CustomBlockPlaceEvent;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.model.PermissionHolder;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.PermissionNode;
import net.momirealms.customcrops.api.event.CropBreakEvent;
import net.momirealms.customfishing.api.event.FishingResultEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.illustro.pixelprofile.PixelProfiler;
import org.illustro.pixelprofile.currency.CurrencyManager;

public final class BMSBattlePass
extends JavaPlugin
implements Listener,
CommandExecutor {
    Battlepass pass;
    CurrencyManager wallet;
    YamlConfiguration ledger;
    File ledgerFile;
    NamespacedKey placedKey;
    final Map<String, Long> recent = new HashMap<String, Long>();
    EarnedXP earned;
    RewardChoices choices;
    PassCalendar calendar;
    EventSubscription<?> premiumSubscription;
    BPExpansion expansion;
    final Map<UUID, long[]> harvestBudget = new HashMap<UUID, long[]>();
    final Map<UUID, long[]> catchXP = new HashMap<UUID, long[]>();
    final Map<UUID, String> markedSeason = new HashMap<UUID, String>();
    static final String PREMIUM = "al.battlepass.premium";
    static final String ULTIMATE = "bms.battlepass.ultimate";
    static final String TEST = "BMSBP_Test";
    static final UUID TEST_UUID = UUID.nameUUIDFromBytes("OfflinePlayer:BMSBP_Test".getBytes(StandardCharsets.UTF_8));

    public void onEnable() {
        this.saveDefaultConfig();
        this.ledgerFile = new File(this.getDataFolder(), "deliveries.yml");
        this.ledger = YamlConfiguration.loadConfiguration((File)this.ledgerFile);
        this.placedKey = new NamespacedKey((Plugin)this, "placed-ores");
        this.pass = (Battlepass)this.getServer().getPluginManager().getPlugin("AnotherLevelBattlepass");
        if (this.pass == null) {
            for (PixelProfiler pixelProfiler : this.getServer().getPluginManager().getPlugins()) {
                Battlepass battlepass;
                if (!(pixelProfiler instanceof Battlepass)) continue;
                this.pass = battlepass = (Battlepass)pixelProfiler;
            }
        }
        if (this.pass == null) {
            throw new IllegalStateException("AnotherLevelBattlePass not available");
        }
        try {
            PixelProfiler pixelProfiler = (PixelProfiler)this.getServer().getPluginManager().getPlugin("PixelProfiler");
            Field field = PixelProfiler.class.getDeclaredField("currencyManager");
            field.setAccessible(true);
            this.wallet = (CurrencyManager)field.get(pixelProfiler);
        }
        catch (Exception exception) {
            throw new IllegalStateException("Cannot connect Shards wallet", exception);
        }
        this.getCommand("bmsbp").setExecutor((CommandExecutor)this);
        this.getCommand("bpchoices").setExecutor((CommandExecutor)this);
        this.getServer().getPluginManager().registerEvents((Listener)this, (Plugin)this);
        try {
            this.calendar = new PassCalendar(this);
            this.earned = new EarnedXP(this);
            this.choices = new RewardChoices(this);
        }
        catch (Exception exception) {
            throw new IllegalStateException("Cannot start persistent Battle Pass rules", exception);
        }
        this.expansion = new BPExpansion(this);
        this.expansion.register();
        this.premiumSubscription = LuckPermsProvider.get().getEventBus().subscribe((Object)this, NodeAddEvent.class, nodeAddEvent -> {
            PermissionHolder permissionHolder = nodeAddEvent.getTarget();
            if (permissionHolder instanceof User) {
                User user = (User)permissionHolder;
                if (nodeAddEvent.getNode().getKey().equals(PREMIUM)) {
                    Bukkit.getScheduler().runTask((Plugin)this, () -> this.boundPremium(user));
                }
            }
        });
        for (Field field : Bukkit.getOnlinePlayers()) {
            this.resume((Player)field);
        }
        Bukkit.getScheduler().runTaskTimer((Plugin)this, () -> {
            this.recent.entrySet().removeIf(entry -> System.currentTimeMillis() - (Long)entry.getValue() > 15000L);
            this.catchXP.entrySet().removeIf(entry -> System.currentTimeMillis() - ((long[])entry.getValue())[0] > 60000L);
        }, 1200L, 1200L);
        this.getLogger().info("Ready: season=" + this.season() + ", XP curve=" + String.valueOf(this.curve().subList(0, 3)) + ", total-to-100=" + this.prefix(100));
    }

    public void onDisable() {
        if (this.expansion != null) {
            this.expansion.unregister();
        }
        if (this.premiumSubscription != null) {
            this.premiumSubscription.close();
        }
        if (this.choices != null) {
            LuckPermsProvider.get().getContextManager().unregisterCalculator((ContextCalculator)this.choices);
            this.choices.access.clear();
        }
    }

    String season() {
        String string = this.getConfig().getString("season-id", "season-2026-12");
        if (!string.matches("[a-zA-Z0-9_-]{1,64}")) {
            throw new IllegalStateException("Invalid season-id");
        }
        return string;
    }

    boolean passActive() {
        return this.calendar != null && this.calendar.active();
    }

    List<Integer> curve() {
        return J.getExpTable((String)a.getInstance().getActiveExpTable());
    }

    long prefix(int n) {
        long l = 0L;
        for (int i = 1; i < n; ++i) {
            l += (long)this.curve().get(i - 1).intValue();
        }
        return l;
    }

    long total(String string) {
        r.a a2 = this.pass.getDatabaseManager().loadProgress(string);
        return this.prefix(a2.level()) + (long)a2.exp();
    }

    void flush(String string) {
        this.pass.getExpSourceManager().flush(string, true);
        r.a a2 = this.pass.getDatabaseManager().loadProgress(string);
        if (a2.level() > 0 && a2.level() < 100 && a2.exp() >= this.curve().get(a2.level() - 1)) {
            try {
                Method method = r.class.getDeclaredMethod("applyExperience", String.class, Integer.TYPE, Boolean.TYPE);
                Method method2 = r.class.getDeclaredMethod("submit", String.class, Runnable.class, Boolean.TYPE);
                method.setAccessible(true);
                method2.setAccessible(true);
                method2.invoke((Object)this.pass.getDatabaseManager(), string, () -> {
                    try {
                        method.invoke((Object)this.pass.getDatabaseManager(), string, 0, false);
                    }
                    catch (Exception exception) {
                        throw new IllegalStateException(exception);
                    }
                }, true);
            }
            catch (Exception exception) {
                throw new IllegalStateException("Cannot normalize saved XP", exception);
            }
        }
    }

    void saveLedger() {
        try {
            Files.createDirectories(this.getDataFolder().toPath(), new FileAttribute[0]);
            Path path = this.ledgerFile.toPath().resolveSibling("deliveries.yml.tmp");
            Files.writeString(path, (CharSequence)this.ledger.saveToString(), new OpenOption[0]);
            try {
                Files.move(path, this.ledgerFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
                Files.move(path, this.ledgerFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        catch (IOException iOException) {
            throw new IllegalStateException("Cannot save delivery ledger", iOException);
        }
    }

    String root(String string) {
        return "orders." + string;
    }

    String ultimateOrder(String string) {
        ConfigurationSection configurationSection = this.ledger.getConfigurationSection("orders");
        if (configurationSection == null) {
            return null;
        }
        for (String string2 : configurationSection.getKeys(false)) {
            String string3 = this.root(string2);
            if (!string.equalsIgnoreCase(this.ledger.getString(string3 + ".name")) || !this.season().equals(this.ledger.getString(string3 + ".season")) || !"ultimate".equals(this.ledger.getString(string3 + ".product")) || "CANCELLED".equals(this.ledger.getString(string3 + ".state"))) continue;
            return string2;
        }
        return null;
    }

    String reserve(String string, UUID uUID, String string2, int n, long l, String string3) {
        return this.reserve(string, uUID, string2, n, l, string3, null, 0);
    }

    String reserve(String string, UUID uUID, String string2, int n, long l, String string3, String string4, int n2) {
        String string5 = string4 == null ? UUID.randomUUID().toString() : UUID.nameUUIDFromBytes(("website:" + string4).getBytes(StandardCharsets.UTF_8)).toString();
        String string6 = this.root(string5);
        if (this.ledger.contains(string6)) {
            return string5;
        }
        this.ledger.set(string6 + ".name", (Object)string);
        if (uUID != null) {
            this.ledger.set(string6 + ".uuid", (Object)uUID.toString());
        }
        this.ledger.set(string6 + ".season", (Object)this.season());
        this.ledger.set(string6 + ".product", (Object)string2);
        this.ledger.set(string6 + ".price", (Object)n);
        this.ledger.set(string6 + ".target-total-xp", (Object)l);
        this.ledger.set(string6 + ".state", (Object)string3);
        this.ledger.set(string6 + ".created", (Object)System.currentTimeMillis());
        if (string4 != null) {
            this.ledger.set(string6 + ".website-order", (Object)string4);
        }
        this.ledger.set(string6 + ".xp-amount", (Object)n2);
        this.saveLedger();
        return string5;
    }

    void state(String string, String string2) {
        this.ledger.set(this.root(string) + ".state", (Object)string2);
        this.saveLedger();
    }

    void permission(User user, String string, boolean bl) {
        for (Node node : new ArrayList(user.getNodes())) {
            if (!node.getKey().equals(string) || !node.getContexts().isEmpty()) continue;
            user.data().remove(node);
        }
        PermissionNode.Builder builder = (PermissionNode.Builder)PermissionNode.builder((String)string).value(bl);
        if (string.equals(PREMIUM) && bl && !this.calendar.fullSeason()) {
            builder.expiry((TemporalAccessor)this.calendar.end);
        }
        user.data().add((Node)builder.build());
        LuckPermsProvider.get().getUserManager().saveUser(user).join();
    }

    void boundPremium(User user) {
        if (this.calendar.fullSeason()) {
            boolean bl = false;
            for (Node node : new ArrayList(user.getNodes())) {
                if (!node.getKey().equals(PREMIUM) || !node.getValue() || !node.getContexts().isEmpty() || !node.hasExpiry()) continue;
                String string = "premium-before-full-season." + String.valueOf(user.getUniqueId());
                if (!this.ledger.contains(string)) {
                    this.ledger.set(string + ".expiry", (Object)node.getExpiry().toString());
                    this.saveLedger();
                }
                user.data().remove(node);
                user.data().add((Node)((PermissionNode.Builder)PermissionNode.builder((String)PREMIUM).value(true)).build());
                bl = true;
            }
            if (bl) {
                LuckPermsProvider.get().getUserManager().saveUser(user).join();
            }
            return;
        }
        boolean bl = false;
        for (Node node : new ArrayList(user.getNodes())) {
            if (!node.getKey().equals(PREMIUM) || !node.getValue() || !node.getContexts().isEmpty() || node.hasExpiry() && !node.getExpiry().isAfter(this.calendar.end)) continue;
            String string = "premium-before-monthly." + String.valueOf(user.getUniqueId());
            if (!this.ledger.contains(string)) {
                this.ledger.set(string + ".permission", (Object)node.getKey());
                this.ledger.set(string + ".expiry", (Object)(node.hasExpiry() ? node.getExpiry().toString() : "permanent"));
                this.saveLedger();
            }
            user.data().remove(node);
            user.data().add((Node)((PermissionNode.Builder)((PermissionNode.Builder)PermissionNode.builder((String)PREMIUM).value(true)).expiry((TemporalAccessor)this.calendar.end)).build());
            bl = true;
        }
        if (bl) {
            LuckPermsProvider.get().getUserManager().saveUser(user).join();
        }
    }

    void syncMarker(Player player) {
        User user = LuckPermsProvider.get().getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            return;
        }
        this.boundPremium(user);
        String string = this.ultimateOrder(player.getName());
        boolean bl = string != null && "DONE".equals(this.ledger.getString(this.root(string) + ".state"));
        this.permission(user, ULTIMATE, bl);
        this.markedSeason.put(player.getUniqueId(), this.season());
    }

    long target(String string, String string2) {
        this.flush(string);
        r.a a2 = this.pass.getDatabaseManager().loadProgress(string);
        int n = a2.level();
        if (n < 1 || n > 100) {
            throw new IllegalStateException("Battle Pass profile is not loaded");
        }
        if (string2.equals("premium")) {
            return this.total(string);
        }
        int n2 = string2.equals("ultimate") ? 30 : 1;
        return this.prefix(Math.min(100, n + n2)) + (long)Math.min(a2.exp(), this.curve().get(99));
    }

    void deliver(String string, Player player) {
        String string2 = this.root(string);
        String string3 = this.ledger.getString(string2 + ".product");
        String string4 = player.getName();
        if (!this.season().equals(this.ledger.getString(string2 + ".season"))) {
            throw new IllegalStateException("Pending order belongs to another season; admin review required");
        }
        User user = LuckPermsProvider.get().getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            throw new IllegalStateException("Permissions are still loading");
        }
        String string5 = this.ledger.getString(string2 + ".state");
        if ("DONE".equals(string5)) {
            return;
        }
        if ("QUEUED".equals(string5)) {
            this.ledger.set(string2 + ".uuid", (Object)player.getUniqueId().toString());
            this.ledger.set(string2 + ".target-total-xp", (Object)(string3.equals("xp") ? Math.min(this.prefix(100) + (long)this.curve().get(99).intValue(), this.total(string4) + (long)this.ledger.getInt(string2 + ".xp-amount")) : this.target(string4, string3)));
            this.state(string, "PAID");
        }
        if (!List.of("PAID", "DELIVERING").contains(this.ledger.getString(string2 + ".state"))) {
            throw new IllegalStateException("Payment requires admin review; not charging again");
        }
        this.state(string, "DELIVERING");
        if (List.of("premium", "ultimate").contains(string3)) {
            this.permission(user, PREMIUM, true);
        }
        if (!string3.equals("premium")) {
            this.flush(string4);
            long l = this.ledger.getLong(string2 + ".target-total-xp") - this.total(string4);
            if (l > 0L) {
                this.pass.getDatabaseManager().addExperience(string4, Math.toIntExact(l), true, true);
                if (this.total(string4) < this.ledger.getLong(string2 + ".target-total-xp")) {
                    throw new IllegalStateException("XP save verification failed");
                }
            }
        }
        if (string3.equals("ultimate")) {
            this.permission(user, ULTIMATE, true);
        }
        this.state(string, "DONE");
        player.sendMessage(String.valueOf(ChatColor.GREEN) + "Battle Pass " + string3 + " delivered. Level " + this.pass.getDatabaseManager().getLvl(string4) + ".");
        this.getLogger().info("DELIVERED " + string3 + " player=" + string4 + " order=" + string);
    }

    boolean pending(String string) {
        ConfigurationSection configurationSection = this.ledger.getConfigurationSection("orders");
        if (configurationSection == null) {
            return false;
        }
        for (String string2 : configurationSection.getKeys(false)) {
            String string3 = this.root(string2);
            if (!string.equalsIgnoreCase(this.ledger.getString(string3 + ".name")) || !this.season().equals(this.ledger.getString(string3 + ".season")) || List.of("DONE", "CANCELLED").contains(this.ledger.getString(string3 + ".state"))) continue;
            return true;
        }
        return false;
    }

    int levelPrice(int n) {
        if (n < 1 || n >= 100) {
            return 0;
        }
        int n2 = this.getConfig().getInt("prices.level-up-shards-per-100-xp", 5);
        if (n2 < 1) {
            throw new IllegalStateException("XP price must be positive");
        }
        return Math.toIntExact(((long)this.curve().get(n - 1).intValue() * (long)n2 + 99L) / 100L);
    }

    int ultimatePrice() {
        int n = this.getConfig().getInt("prices.ultimate-shards", 1000);
        if (n < 1) {
            throw new IllegalStateException("Ultimate price must be positive");
        }
        return n;
    }

    void buy(Player player, String string) {
        int n;
        if (!this.passActive()) {
            throw new IllegalStateException("Battle Pass is not active");
        }
        if (!List.of("premium", "ultimate", "level").contains(string)) {
            throw new IllegalArgumentException("Unknown product");
        }
        if (this.pending(player.getName())) {
            throw new IllegalStateException("A delivery is pending; reconnect or contact staff");
        }
        if (!this.season().equals(this.markedSeason.get(player.getUniqueId()))) {
            this.syncMarker(player);
        }
        if (string.equals("premium") && player.hasPermission(PREMIUM)) {
            throw new IllegalStateException("You already have Premium");
        }
        if (string.equals("ultimate") && this.ultimateOrder(player.getName()) != null) {
            throw new IllegalStateException("Ultimate already claimed this season");
        }
        this.flush(player.getName());
        int n2 = this.pass.getDatabaseManager().getLvl(player.getName());
        if (n2 < 1) {
            throw new IllegalStateException("Battle Pass is still loading");
        }
        if (string.equals("level") && n2 >= 100) {
            throw new IllegalStateException("Maximum level reached");
        }
        int n3 = string.equals("premium") ? 600 : (n = string.equals("ultimate") ? this.ultimatePrice() : this.levelPrice(n2));
        if (!this.wallet.loaded(player.getUniqueId())) {
            throw new IllegalStateException("Shards wallet is still loading");
        }
        if (!this.wallet.has(player.getUniqueId(), "shard", (double)n)) {
            throw new IllegalStateException("You need " + n + " Shards");
        }
        String string2 = this.reserve(player.getName(), player.getUniqueId(), string, n, this.target(player.getName(), string), "PREPARED");
        this.state(string2, "PAYING");
        if (!this.wallet.take(player, "shard", (double)n, "battlepass", string2)) {
            this.state(string2, "CANCELLED");
            throw new IllegalStateException("Insufficient Shards");
        }
        this.wallet.flush();
        this.state(string2, "PAID");
        this.deliver(string2, player);
    }

    void ultimate(CommandSender commandSender, String string) {
        if (!this.passActive()) {
            throw new IllegalStateException("Battle Pass is not active");
        }
        if (!string.matches("[A-Za-z0-9_.]{1,16}")) {
            throw new IllegalArgumentException("Invalid player name");
        }
        if (this.ultimateOrder(string) != null) {
            throw new IllegalStateException("Ultimate is already claimed or queued this pass");
        }
        Player player = Bukkit.getPlayerExact((String)string);
        if (player != null && this.pending(player.getName())) {
            throw new IllegalStateException("Existing delivery pending");
        }
        String string2 = this.reserve(player == null ? string : player.getName(), player == null ? null : player.getUniqueId(), "ultimate", 0, player == null ? 0L : this.target(player.getName(), "ultimate"), player == null ? "QUEUED" : "PAID");
        if (player != null) {
            this.deliver(string2, player);
        }
        commandSender.sendMessage("BMSBP Ultimate " + (player == null ? "QUEUED for next login" : "DELIVERED") + " to " + string + "; no Shards charged; order=" + string2);
    }

    void website(CommandSender commandSender, String string, String string2, int n, String string3) {
        long l;
        String string4;
        String string5;
        if (!this.passActive()) {
            throw new IllegalStateException("Battle Pass is not active");
        }
        if (!string.matches("[A-Za-z0-9_.]{1,16}")) {
            throw new IllegalArgumentException("Invalid player name");
        }
        if (string3 != null && !string3.matches("[A-Za-z0-9_-]{1,80}")) {
            throw new IllegalArgumentException("Order ID must be letters, numbers, underscore or hyphen");
        }
        if (string2.equals("xp") && (n < 1 || n > 10000000)) {
            throw new IllegalArgumentException("XP amount must be 1..10000000");
        }
        Player player = Bukkit.getPlayerExact((String)string);
        if (player != null) {
            this.flush(player.getName());
        }
        if (!this.ledger.getString((string5 = this.root(string4 = this.reserve(player == null ? string : player.getName(), player == null ? null : player.getUniqueId(), string2, 0, l = player == null ? 0L : (string2.equals("xp") ? Math.min(this.prefix(100) + (long)this.curve().get(99).intValue(), this.total(player.getName()) + (long)n) : this.total(player.getName())), player == null ? "QUEUED" : "PAID", string3, n))) + ".name").equalsIgnoreCase(string) || !this.ledger.getString(string5 + ".product").equals(string2) || this.ledger.getInt(string5 + ".xp-amount") != n) {
            throw new IllegalArgumentException("Order ID is already used for a different delivery");
        }
        if (player != null) {
            this.deliver(string4, player);
        }
        commandSender.sendMessage("BMSBP WEBSITE " + string2 + " " + this.ledger.getString(string5 + ".state") + " player=" + string + " order=" + string4 + "; no Shards charged");
    }

    void resume(Player player) {
        Bukkit.getScheduler().runTaskLater((Plugin)this, () -> {
            if (!player.isOnline()) {
                return;
            }
            try {
                this.flush(player.getName());
                this.syncMarker(player);
                ConfigurationSection configurationSection = this.ledger.getConfigurationSection("orders");
                if (configurationSection != null) {
                    for (String string : configurationSection.getKeys(false)) {
                        String string2 = this.root(string);
                        String string3 = this.ledger.getString(string2 + ".state");
                        if (!player.getName().equalsIgnoreCase(this.ledger.getString(string2 + ".name")) || !this.season().equals(this.ledger.getString(string2 + ".season")) || !List.of("QUEUED", "PAID", "DELIVERING").contains(string3)) continue;
                        this.deliver(string, player);
                    }
                }
            }
            catch (Exception exception) {
                this.getLogger().warning("Delivery pending for " + player.getName() + ": " + exception.getMessage());
                player.sendMessage(String.valueOf(ChatColor.YELLOW) + "Battle Pass delivery pending: " + exception.getMessage());
            }
        }, 40L);
    }

    @EventHandler
    public void join(PlayerJoinEvent playerJoinEvent) {
        this.resume(playerJoinEvent.getPlayer());
    }

    @EventHandler
    public void quit(PlayerQuitEvent playerQuitEvent) {
        this.harvestBudget.remove(playerQuitEvent.getPlayer().getUniqueId());
        this.markedSeason.remove(playerQuitEvent.getPlayer().getUniqueId());
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        Object object;
        if (commandSender instanceof Player) {
            object = (Player)commandSender;
            if (command.getName().equalsIgnoreCase("bpchoices") || stringArray.length == 1 && stringArray[0].equalsIgnoreCase("choices")) {
                this.choices.open((Player)object);
                return true;
            }
        }
        if (commandSender instanceof Player) {
            object = (Player)commandSender;
            if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("limit")) {
                object.sendMessage(this.earned.status(object.getUniqueId()));
                return true;
            }
        }
        if (commandSender instanceof Player && !commandSender.hasPermission("bms.battlepass.admin")) {
            commandSender.sendMessage(String.valueOf(ChatColor.RED) + "Staff command. Use the Battle Pass shop.");
            return true;
        }
        try {
            if (stringArray.length == 2 && stringArray[0].equalsIgnoreCase("ultimate")) {
                this.ultimate(commandSender, stringArray[1]);
                return true;
            }
            if (stringArray.length >= 2 && stringArray[0].equalsIgnoreCase("premium")) {
                this.website(commandSender, stringArray[1], "premium", 0, stringArray.length > 2 ? stringArray[2] : null);
                return true;
            }
            if (stringArray.length >= 3 && stringArray[0].equalsIgnoreCase("addexp")) {
                this.website(commandSender, stringArray[1], "xp", Integer.parseInt(stringArray[2]), stringArray.length > 3 ? stringArray[3] : null);
                return true;
            }
            if (stringArray.length == 3 && stringArray[0].equalsIgnoreCase("buy")) {
                object = Bukkit.getPlayerExact((String)stringArray[1]);
                if (object == null) {
                    throw new IllegalStateException("Player must be online for a Shards purchase");
                }
                try {
                    this.buy((Player)object, stringArray[2].toLowerCase(Locale.ROOT));
                }
                catch (Exception exception) {
                    object.sendMessage(String.valueOf(ChatColor.RED) + exception.getMessage());
                    throw exception;
                }
                return true;
            }
            if (stringArray.length == 2 && stringArray[0].equalsIgnoreCase("status")) {
                object = stringArray[1];
                commandSender.sendMessage("BMSBP " + (String)object + ": level=" + this.pass.getDatabaseManager().getLvl((String)object) + ", xp=" + this.pass.getDatabaseManager().getExp((String)object) + ", season=" + this.season() + ", ultimate=" + this.ultimateOrder((String)object) + ", pending=" + this.pending((String)object));
                return true;
            }
            if (stringArray.length >= 2 && stringArray[0].equalsIgnoreCase("xpset")) {
                this.xpSet(commandSender, stringArray);
                return true;
            }
            if (stringArray.length == 2 && stringArray[0].equalsIgnoreCase("choices")) {
                object = Bukkit.getPlayerExact((String)stringArray[1]);
                if (object == null) {
                    throw new IllegalArgumentException("Player must be online");
                }
                this.choices.open((Player)object);
                return true;
            }
            if (stringArray.length >= 1 && stringArray[0].equalsIgnoreCase("limit")) {
                if (stringArray.length == 2) {
                    object = Bukkit.getPlayerExact((String)stringArray[1]);
                    if (object == null) {
                        throw new IllegalArgumentException("Player must be online");
                    }
                    commandSender.sendMessage(this.earned.status(object.getUniqueId()));
                    return true;
                }
                if (stringArray.length == 3) {
                    object = stringArray[1].toUpperCase(Locale.ROOT);
                    if (!List.of("WEEKLY", "DAILY", "NONE").contains(object)) {
                        throw new IllegalArgumentException("Mode must be WEEKLY, DAILY or NONE");
                    }
                    int n = Integer.parseInt(stringArray[2]);
                    if (n < 0) {
                        throw new IllegalArgumentException("Limit must be >= 0");
                    }
                    Files.createDirectories(this.getDataFolder().toPath().resolve("config-backups"), new FileAttribute[0]);
                    Files.copy(new File(this.getDataFolder(), "config.yml").toPath(), this.getDataFolder().toPath().resolve("config-backups/" + System.currentTimeMillis() + "-limit.yml"), new CopyOption[0]);
                    this.getConfig().set("xp-limit.mode", object);
                    if (!((String)object).equals("NONE")) {
                        this.getConfig().set("xp-limit." + ((String)object).toLowerCase(Locale.ROOT), (Object)n);
                    }
                    this.saveConfig();
                    this.earned.reload();
                    commandSender.sendMessage("Earned XP limit active: " + (String)object + " " + n + "; existing earning history preserved");
                    return true;
                }
            }
            if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("xprates")) {
                commandSender.sendMessage("BMSBP XP mining=" + this.getConfig().getBoolean("mining.enabled", true) + ", normalfish=" + this.getConfig().getInt("fishing.normal-xp", 3) + ", customfish=" + this.getConfig().getInt("fishing.custom-xp", 5) + ", customcrop=" + this.getConfig().getInt("farming.custom-xp", 2) + ", vanillacrop=" + this.getConfig().getInt("farming.vanilla-xp", 0));
                commandSender.sendMessage("Bridge playtime=" + this.earned.sources.getInt("sources.playtime.exp") + " per " + this.earned.sources.getInt("sources.playtime.interval") + " seconds; native duplicate sources disabled; limit=" + this.earned.mode + " " + (this.earned.mode.equals("WEEKLY") ? this.earned.weekly : this.earned.daily));
                return true;
            }
            if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("reload")) {
                this.reloadConfig();
                this.calendar.reload();
                this.earned.reload();
                this.choices.reload();
                for (Player player : Bukkit.getOnlinePlayers()) {
                    this.syncMarker(player);
                    this.choices.sync(player);
                }
                commandSender.sendMessage("BMSBP configuration reloaded; pass=" + this.season());
                return true;
            }
            if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("catalog")) {
                this.choices.exportCatalog();
                commandSender.sendMessage("BMSBP catalog exported: " + this.choices.catalog.size() + " products; " + this.choices.entries().size() + " reward choice entries");
                for (RewardChoices.Entry entry : this.choices.entries()) {
                    commandSender.sendMessage("BMSBP ENTRY " + entry.key() + " eligible=" + this.choices.products(entry).size());
                }
                return true;
            }
            if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("selftest")) {
                if (commandSender instanceof Player) {
                    throw new IllegalStateException("Console only");
                }
                this.selftest(commandSender);
                return true;
            }
            commandSender.sendMessage("bmsbp ultimate <player> | buy <online-player> <premium|ultimate|level> | status <player> | reload | selftest");
        }
        catch (Exception exception) {
            commandSender.sendMessage(String.valueOf(ChatColor.RED) + "BMSBP FAILED: " + exception.getMessage());
            this.getLogger().warning("Command failed: " + exception.getMessage());
        }
        return true;
    }

    boolean survival(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    int vanilla(Block block) {
        return this.getConfig().getBoolean("mining.enabled", true) ? this.getConfig().getInt("mining.vanilla." + block.getType().name(), 0) : 0;
    }

    int custom(String string) {
        return this.getConfig().getBoolean("mining.enabled", true) ? this.getConfig().getInt("mining.custom." + string.replace(':', '/'), 0) : 0;
    }

    int blockCode(Block block) {
        return (block.getX() & 0xF) << 20 | (block.getZ() & 0xF) << 16 | block.getY() & 0xFFFF;
    }

    boolean removePlaced(Block block) {
        PersistentDataContainer persistentDataContainer = block.getChunk().getPersistentDataContainer();
        int[] nArray = (int[])persistentDataContainer.get(this.placedKey, PersistentDataType.INTEGER_ARRAY);
        if (nArray == null) {
            return false;
        }
        int n = this.blockCode(block);
        if (Arrays.stream(nArray).noneMatch(n2 -> n2 == n)) {
            return false;
        }
        int[] nArray2 = Arrays.stream(nArray).filter(n2 -> n2 != n).toArray();
        if (nArray2.length == 0) {
            persistentDataContainer.remove(this.placedKey);
        } else {
            persistentDataContainer.set(this.placedKey, PersistentDataType.INTEGER_ARRAY, (Object)nArray2);
        }
        return true;
    }

    void markPlaced(Block block) {
        PersistentDataContainer persistentDataContainer = block.getChunk().getPersistentDataContainer();
        int[] nArray = (int[])persistentDataContainer.getOrDefault(this.placedKey, PersistentDataType.INTEGER_ARRAY, (Object)new int[0]);
        int n = this.blockCode(block);
        if (Arrays.stream(nArray).anyMatch(n2 -> n2 == n)) {
            return;
        }
        int[] nArray2 = Arrays.copyOf(nArray, nArray.length + 1);
        nArray2[nArray.length] = n;
        persistentDataContainer.set(this.placedKey, PersistentDataType.INTEGER_ARRAY, (Object)nArray2);
    }

    boolean once(String string) {
        long l = System.currentTimeMillis();
        Long l2 = this.recent.put(string, l);
        return l2 == null || !string.startsWith("fish:") && l - l2 > 500L;
    }

    String location(Block block) {
        return String.valueOf(block.getWorld().getUID()) + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
    }

    void reward(Player player, int n) {
        if (this.earned != null) {
            this.earned.reward(player, n);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void place(BlockPlaceEvent blockPlaceEvent) {
        if (this.vanilla(blockPlaceEvent.getBlock()) > 0) {
            this.markPlaced(blockPlaceEvent.getBlock());
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void customPlace(CustomBlockPlaceEvent customBlockPlaceEvent) {
        if (this.custom(customBlockPlaceEvent.getNamespacedID()) > 0) {
            this.markPlaced(customBlockPlaceEvent.getBlock());
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void customBreak(CustomBlockBreakEvent customBlockBreakEvent) {
        int n = this.custom(customBlockBreakEvent.getNamespacedID());
        if (n <= 0) {
            return;
        }
        boolean bl = this.removePlaced(customBlockBreakEvent.getBlock());
        if (!bl && this.survival(customBlockBreakEvent.getPlayer()) && customBlockBreakEvent.getPlayer().getInventory().getItemInMainHand().getType().name().endsWith("PICKAXE") && this.once("ore:" + this.location(customBlockBreakEvent.getBlock()))) {
            this.reward(customBlockBreakEvent.getPlayer(), n);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void blockBreak(BlockBreakEvent blockBreakEvent) {
        Ageable ageable;
        Block block = blockBreakEvent.getBlock();
        if (CustomBlock.byAlreadyPlaced((Block)block) != null) {
            return;
        }
        int n = this.vanilla(block);
        if (n > 0) {
            boolean bl = this.removePlaced(block);
            if (!bl && blockBreakEvent.isDropItems() && !block.getDrops(blockBreakEvent.getPlayer().getInventory().getItemInMainHand(), (Entity)blockBreakEvent.getPlayer()).isEmpty() && this.once("ore:" + this.location(block))) {
                this.reward(blockBreakEvent.getPlayer(), n);
            }
            return;
        }
        BlockData blockData = block.getBlockData();
        if (blockData instanceof Ageable && (ageable = (Ageable)blockData).getAge() == ageable.getMaximumAge() && this.getConfig().getStringList("farming.vanilla-crops").contains(block.getType().name())) {
            this.harvest(blockBreakEvent.getPlayer(), this.location(block), this.getConfig().getInt("farming.vanilla-xp", 4));
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void piston(BlockPistonExtendEvent blockPistonExtendEvent) {
        for (Block block : blockPistonExtendEvent.getBlocks()) {
            Block block2 = block.getRelative(blockPistonExtendEvent.getDirection());
            if (this.vanilla(block) <= 0 && CustomBlock.byAlreadyPlaced((Block)block) == null) continue;
            this.markPlaced(block2);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void pistonBack(BlockPistonRetractEvent blockPistonRetractEvent) {
        for (Block block : blockPistonRetractEvent.getBlocks()) {
            Block block2 = block.getRelative(blockPistonRetractEvent.getDirection());
            if (this.vanilla(block) <= 0 && CustomBlock.byAlreadyPlaced((Block)block) == null) continue;
            this.markPlaced(block2);
        }
    }

    void harvest(Player player, String string, int n) {
        if (!this.survival(player) || !this.once("crop:" + string)) {
            return;
        }
        long l = System.currentTimeMillis() / 60000L;
        long[] lArray = this.harvestBudget.computeIfAbsent(player.getUniqueId(), uUID -> new long[]{l, 0L});
        if (lArray[0] != l) {
            lArray[0] = l;
            lArray[1] = 0L;
        }
        int n2 = (int)Math.min((long)n, Math.max(0L, (long)this.getConfig().getInt("farming.max-xp-per-minute", 40) - lArray[1]));
        lArray[1] = lArray[1] + (long)n2;
        this.reward(player, n2);
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void crop(CropBreakEvent cropBreakEvent) {
        Player player;
        Entity entity;
        block5: {
            block4: {
                entity = cropBreakEvent.entityBreaker();
                if (!(entity instanceof Player)) break block4;
                player = (Player)entity;
                if (cropBreakEvent.reason().name().equals("BREAK")) break block5;
            }
            return;
        }
        entity = cropBreakEvent.cropConfig().stageByID(cropBreakEvent.cropStageItemID());
        if (entity != null && entity.point() >= cropBreakEvent.cropConfig().maxPoints()) {
            this.harvest(player, cropBreakEvent.location().toString(), this.getConfig().getInt("farming.custom-xp", 12));
        }
    }

    /*
     * Exception decompiling
     */
    int fishDelta(UUID var1_1, int var2_2) {
        /*
         * This method has failed to decompile.  When submitting a bug report, please provide this stack trace, and (if you hold appropriate legal rights) the relevant class file.
         * 
         * java.lang.UnsupportedOperationException
         *     at org.benf.cfr.reader.bytecode.analysis.parse.expression.NewAnonymousArray.getDimSize(NewAnonymousArray.java:142)
         *     at org.benf.cfr.reader.bytecode.analysis.opgraph.op4rewriters.LambdaRewriter.isNewArrayLambda(LambdaRewriter.java:455)
         *     at org.benf.cfr.reader.bytecode.analysis.opgraph.op4rewriters.LambdaRewriter.rewriteDynamicExpression(LambdaRewriter.java:409)
         *     at org.benf.cfr.reader.bytecode.analysis.opgraph.op4rewriters.LambdaRewriter.rewriteDynamicExpression(LambdaRewriter.java:167)
         *     at org.benf.cfr.reader.bytecode.analysis.opgraph.op4rewriters.LambdaRewriter.rewriteExpression(LambdaRewriter.java:105)
         *     at org.benf.cfr.reader.bytecode.analysis.parse.rewriters.ExpressionRewriterHelper.applyForwards(ExpressionRewriterHelper.java:12)
         *     at org.benf.cfr.reader.bytecode.analysis.parse.expression.AbstractMemberFunctionInvokation.applyExpressionRewriterToArgs(AbstractMemberFunctionInvokation.java:101)
         *     at org.benf.cfr.reader.bytecode.analysis.parse.expression.AbstractMemberFunctionInvokation.applyExpressionRewriter(AbstractMemberFunctionInvokation.java:88)
         *     at org.benf.cfr.reader.bytecode.analysis.opgraph.op4rewriters.LambdaRewriter.rewriteExpression(LambdaRewriter.java:103)
         *     at org.benf.cfr.reader.bytecode.analysis.structured.statement.StructuredAssignment.rewriteExpressions(StructuredAssignment.java:146)
         *     at org.benf.cfr.reader.bytecode.analysis.opgraph.op4rewriters.LambdaRewriter.rewrite(LambdaRewriter.java:88)
         *     at org.benf.cfr.reader.bytecode.analysis.opgraph.Op04StructuredStatement.rewriteLambdas(Op04StructuredStatement.java:1137)
         *     at org.benf.cfr.reader.bytecode.CodeAnalyser.getAnalysisInner(CodeAnalyser.java:912)
         *     at org.benf.cfr.reader.bytecode.CodeAnalyser.getAnalysisOrWrapFail(CodeAnalyser.java:278)
         *     at org.benf.cfr.reader.bytecode.CodeAnalyser.getAnalysis(CodeAnalyser.java:201)
         *     at org.benf.cfr.reader.entities.attributes.AttributeCode.analyse(AttributeCode.java:94)
         *     at org.benf.cfr.reader.entities.Method.analyse(Method.java:531)
         *     at org.benf.cfr.reader.entities.ClassFile.analyseMid(ClassFile.java:1055)
         *     at org.benf.cfr.reader.entities.ClassFile.analyseTop(ClassFile.java:942)
         *     at org.benf.cfr.reader.Driver.doJarVersionTypes(Driver.java:257)
         *     at org.benf.cfr.reader.Driver.doJar(Driver.java:139)
         *     at org.benf.cfr.reader.CfrDriverImpl.analyse(CfrDriverImpl.java:76)
         *     at org.benf.cfr.reader.Main.main(Main.java:54)
         */
        throw new IllegalStateException("Decompilation failed");
    }

    void awardCatch(Player player, UUID uUID, int n) {
        if (this.survival(player)) {
            this.reward(player, this.fishDelta(uUID, n));
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void fishing(FishingResultEvent fishingResultEvent) {
        if (fishingResultEvent.getResult() == FishingResultEvent.Result.SUCCESS) {
            boolean bl = fishingResultEvent.getLoot() != null && this.getConfig().getStringList("fishing.custom-fish-loot-ids").contains(fishingResultEvent.getLoot().id());
            this.awardCatch(fishingResultEvent.getPlayer(), fishingResultEvent.getFishHook().getUniqueId(), this.getConfig().getInt(bl ? "fishing.custom-xp" : "fishing.normal-xp", bl ? 5 : 3));
        }
    }

    boolean isCustomFish(ItemStack itemStack) {
        if (itemStack == null || !itemStack.hasItemMeta()) {
            return false;
        }
        ItemMeta itemMeta = itemStack.getItemMeta();
        if (itemMeta.getPersistentDataContainer().getKeys().stream().anyMatch(namespacedKey -> namespacedKey.getNamespace().contains("pyrofishing") || namespacedKey.getNamespace().contains("customfishing"))) {
            return true;
        }
        boolean bl = List.of(Material.COD, Material.SALMON, Material.TROPICAL_FISH, Material.PUFFERFISH).contains(itemStack.getType());
        return bl && (itemMeta.hasDisplayName() || itemMeta.hasCustomModelData());
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void vanillaFish(PlayerFishEvent playerFishEvent) {
        boolean bl;
        boolean bl2 = bl = Bukkit.getPluginManager().isPluginEnabled("BMSFishingMinigame") || !Bukkit.getPluginManager().isPluginEnabled("CustomFishing");
        if (bl && playerFishEvent.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            Bukkit.getScheduler().runTask((Plugin)this, () -> {
                Item item;
                if (playerFishEvent.isCancelled() || !playerFishEvent.getPlayer().isOnline()) {
                    return;
                }
                Entity entity = playerFishEvent.getCaught();
                boolean bl = entity instanceof Item && this.isCustomFish((item = (Item)entity).getItemStack());
                this.awardCatch(playerFishEvent.getPlayer(), playerFishEvent.getHook().getUniqueId(), this.getConfig().getInt(bl ? "fishing.custom-xp" : "fishing.normal-xp", bl ? 5 : 3));
            });
        }
    }

    void xpSet(CommandSender commandSender, String[] stringArray) throws Exception {
        Object object;
        Comparable<Boolean> comparable;
        Object object2;
        String string = stringArray[1].toLowerCase(Locale.ROOT);
        boolean bl = string.equals("mob") || string.equals("playtime");
        File file = bl ? new File(this.pass.getDataFolder(), "expsources.yml") : new File(this.getDataFolder(), "config.yml");
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)file);
        if (string.equals("mining")) {
            if (stringArray.length != 3 || !List.of("on", "off").contains(stringArray[2].toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("bmsbp xpset mining on|off");
            }
            object2 = "mining.enabled";
            comparable = stringArray[2].equalsIgnoreCase("on");
        } else {
            if (string.equals("mob")) {
                if (stringArray.length != 4) {
                    throw new IllegalArgumentException("bmsbp xpset mob <ENTITY> <XP>");
                }
                String string2 = EntityType.valueOf((String)stringArray[2].toUpperCase(Locale.ROOT));
                object2 = "sources.mob-kill.entities." + string2.name();
                object = stringArray[3];
            } else {
                if (stringArray.length != 3) {
                    throw new IllegalArgumentException("bmsbp xpset normalfish|customfish|customcrop|vanillacrop|playtime <XP>");
                }
                object2 = switch (string) {
                    case "normalfish" -> "fishing.normal-xp";
                    case "customfish" -> "fishing.custom-xp";
                    case "customcrop" -> "farming.custom-xp";
                    case "vanillacrop" -> "farming.vanilla-xp";
                    case "playtime" -> "sources.playtime.exp";
                    default -> throw new IllegalArgumentException("Unknown XP setting");
                };
                object = stringArray[2];
            }
            int n = Integer.parseInt((String)object);
            if (n < 0 || n > 100000) {
                throw new IllegalArgumentException("XP must be 0..100000");
            }
            comparable = n;
        }
        object = this.getDataFolder().toPath().resolve("config-backups");
        Files.createDirectories((Path)object, new FileAttribute[0]);
        Files.copy(file.toPath(), object.resolve(System.currentTimeMillis() + "-" + String.valueOf(UUID.randomUUID()) + "-" + file.getName()), new CopyOption[0]);
        yamlConfiguration.set((String)object2, (Object)comparable);
        yamlConfiguration.save(file);
        if (bl) {
            this.pass.getExpSourceManager().reload();
        } else {
            this.reloadConfig();
        }
        this.earned.reload();
        commandSender.sendMessage("BMSBP XP UPDATED " + string + " " + (String)object2 + "=" + String.valueOf(comparable) + "; previous file backed up; active now");
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     * Could not resolve type clashes
     * Loose catch block
     */
    void selftest(CommandSender commandSender) throws Exception {
        block172: {
            Object object2;
            Object object3;
            Object object4;
            ArrayList arrayList;
            User user;
            DataSource dataSource;
            r r2;
            block171: {
                Object object5;
                r.a a2;
                Object object6;
                Object object7;
                if (Bukkit.getPlayerExact((String)TEST) != null) {
                    throw new IllegalStateException("Test profile is online");
                }
                r2 = this.pass.getDatabaseManager();
                Field field = r.class.getDeclaredField("hikari");
                field.setAccessible(true);
                dataSource = (DataSource)field.get(r2);
                try (Connection connection = dataSource.getConnection();){
                    object7 = connection.prepareStatement("SELECT COUNT(*) FROM " + r2.getTable() + " WHERE Nome=?");
                    try {
                        object7.setString(1, TEST);
                        object6 = object7.executeQuery();
                        try {
                            if (object6.next() && object6.getInt(1) > 0) {
                                throw new IllegalStateException("Test row already exists; refusing overwrite");
                            }
                        }
                        finally {
                            if (object6 != null) {
                                object6.close();
                            }
                        }
                    }
                    finally {
                        if (object7 != null) {
                            object7.close();
                        }
                    }
                }
                int n = 0;
                object7 = Instant.parse("2026-01-01T00:00:00Z");
                object6 = ((Instant)object7).plusSeconds(86400L);
                if (PassCalendar.withinWindow(((Instant)object7).minusSeconds(1L), (Instant)object7, (Instant)object6, true) || !PassCalendar.withinWindow(((Instant)object6).plusSeconds(1L), (Instant)object7, (Instant)object6, true) || PassCalendar.withinWindow(((Instant)object6).plusSeconds(1L), (Instant)object7, (Instant)object6, false)) {
                    throw new IllegalStateException("Season lifecycle boundaries");
                }
                n += 3;
                if (this.ultimatePrice() != this.getConfig().getInt("prices.ultimate-shards", 1000)) {
                    throw new IllegalStateException("Ultimate price setting mismatch");
                }
                ++n;
                commandSender.sendMessage("BMSBP ULTIMATE PRICE TEST PASS: " + this.ultimatePrice() + " Shards");
                commandSender.sendMessage("BMSBP SEASON TEST PASS: no timed expiry or auto rollover in season mode; future start remains gated");
                user = null;
                arrayList = null;
                for (int n2 : new int[]{100, 1000, 10000, 20400, 1000000}) {
                    int n3;
                    try (Connection connection = dataSource.getConnection();
                         PreparedStatement preparedStatement = connection.prepareStatement("INSERT INTO " + r2.getTable() + " (Nome,Livello,Esperienza) VALUES (?,1,0)");){
                        preparedStatement.setString(1, TEST);
                        preparedStatement.executeUpdate();
                    }
                    r2.addExperience(TEST, n2, false, true);
                    int n4 = 1;
                    for (n3 = n2; n4 < 100 && n3 >= this.curve().get(n4 - 1); n3 -= this.curve().get(n4 - 1).intValue(), ++n4) {
                    }
                    n3 = Math.min(n3, this.curve().get(99));
                    a2 = r2.loadProgress(TEST);
                    if (a2.level() != n4 || a2.exp() != n3) {
                        throw new IllegalStateException("Carry test " + n2 + " failed: " + String.valueOf(a2));
                    }
                    commandSender.sendMessage("BMSBP TEST PASS native addExperience " + n2 + " => level=" + n4 + ", xp=" + n3);
                    ++n;
                    try (Connection connection = dataSource.getConnection();
                         PreparedStatement preparedStatement = connection.prepareStatement("DELETE FROM " + r2.getTable() + " WHERE Nome=?");){
                        preparedStatement.setString(1, TEST);
                        preparedStatement.executeUpdate();
                    }
                }
                if (this.prefix(100) != 203940L) {
                    throw new IllegalStateException("Total XP mismatch");
                }
                ++n;
                object4 = ((World)Bukkit.getWorlds().getFirst()).getSpawnLocation().getBlock().getRelative(0, -10, 0);
                object3 = object4.getChunk().getPersistentDataContainer();
                object2 = (int[])object3.get(this.placedKey, PersistentDataType.INTEGER_ARRAY);
                try {
                    this.markPlaced((Block)object4);
                    this.markPlaced((Block)object4);
                    if (!this.removePlaced((Block)object4) || this.removePlaced((Block)object4)) {
                        throw new IllegalStateException("Placed ore tracking failed");
                    }
                    ++n;
                    commandSender.sendMessage("BMSBP TEST PASS persistent chunk PDC placed-ore tracking; duplicate placement deduplicated; original data restored");
                }
                finally {
                    if (object2 == null) {
                        object3.remove(this.placedKey);
                    } else {
                        object3.set(this.placedKey, PersistentDataType.INTEGER_ARRAY, object2);
                    }
                }
                String string2 = "fish:" + String.valueOf(UUID.randomUUID());
                if (!this.once(string2) || this.once(string2)) {
                    throw new IllegalStateException("Catch dedup failed");
                }
                this.recent.remove(string2);
                ++n;
                UUID uUID = UUID.randomUUID();
                if (this.fishDelta(uUID, 3) != 3 || this.fishDelta(uUID, 5) != 2 || this.fishDelta(uUID, 5) != 0 || this.fishDelta(uUID, 3) != 0) {
                    throw new IllegalStateException("Fishing split/dedup failed");
                }
                this.catchXP.remove(uUID);
                ++n;
                ItemStack itemStack = new ItemStack(Material.COD);
                if (this.isCustomFish(itemStack)) {
                    throw new IllegalStateException("Plain fish misclassified");
                }
                a2 = itemStack.getItemMeta();
                a2.setDisplayName("Test Custom Fish");
                itemStack.setItemMeta((ItemMeta)a2);
                if (!this.isCustomFish(itemStack)) {
                    throw new IllegalStateException("Custom fish classification failed");
                }
                ++n;
                long l = 0L;
                for (int i = 1; i < 100; ++i) {
                    l += (long)this.levelPrice(i);
                }
                if (this.getConfig().getInt("prices.level-up-shards-per-100-xp", 5) == 5 && (l != 10197L || this.levelPrice(1) != 5 || this.levelPrice(99) != 201)) {
                    throw new IllegalStateException("XP price boundary mismatch");
                }
                ++n;
                commandSender.sendMessage("BMSBP LEVEL PRICE TEST PASS: level1=" + this.levelPrice(1) + ", level99=" + this.levelPrice(99) + ", level1-to100=" + l + " Shards");
                String string3 = this.reserve(TEST, null, "ultimate", 0, 0L, "QUEUED");
                if (!string3.equals(this.ultimateOrder(TEST))) {
                    throw new IllegalStateException("Queue dedup failed");
                }
                ++n;
                this.state(string3, "DONE");
                if (!string3.equals(this.ultimateOrder(TEST))) {
                    throw new IllegalStateException("Done dedup failed");
                }
                ++n;
                this.ledger.set(this.root(string3), null);
                this.saveLedger();
                user = (User)LuckPermsProvider.get().getUserManager().loadUser(TEST_UUID, TEST).join();
                arrayList = new ArrayList(user.getNodes());
                Player player = (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (object, method, objectArray) -> switch (method.getName()) {
                    case "getName" -> TEST;
                    case "getUniqueId" -> TEST_UUID;
                    case "isOnline" -> true;
                    case "toString" -> TEST;
                    case "hashCode" -> TEST_UUID.hashCode();
                    case "equals" -> object == objectArray[0];
                    default -> {
                        Class<?> var5_5 = method.getReturnType();
                        if (var5_5 == Boolean.TYPE) {
                            yield false;
                        }
                        if (var5_5 == Integer.TYPE) {
                            yield 0;
                        }
                        if (var5_5 == Long.TYPE) {
                            yield 0L;
                        }
                        yield null;
                    }
                });
                for (int n5 : new int[]{1, 90}) {
                    int n6;
                    object5 = dataSource.getConnection();
                    try (PreparedStatement preparedStatement = object5.prepareStatement("INSERT INTO " + r2.getTable() + " (Nome,Livello,Esperienza) VALUES (?,?,123)");){
                        preparedStatement.setString(1, TEST);
                        preparedStatement.setInt(2, n5);
                        preparedStatement.executeUpdate();
                    }
                    finally {
                        if (object5 != null) {
                            object5.close();
                        }
                    }
                    object5 = this.reserve(TEST, TEST_UUID, "ultimate", 0, this.target(TEST, "ultimate"), "PAID");
                    this.deliver((String)object5, player);
                    int n7 = n6 = n5 == 1 ? 31 : 100;
                    if (n5 == 1) {
                        n6 = 32;
                    }
                    if (r2.getLvl(TEST) != n6) {
                        throw new IllegalStateException("Ultimate target mismatch at " + n5 + ": " + r2.getLvl(TEST));
                    }
                    long l2 = this.total(TEST);
                    this.deliver((String)object5, player);
                    if (this.total(TEST) != l2) {
                        throw new IllegalStateException("Repeated Ultimate added XP");
                    }
                    if (user.getNodes().stream().noneMatch(node -> node.getKey().equals(PREMIUM) && node.getValue()) || user.getNodes().stream().noneMatch(node -> node.getKey().equals(ULTIMATE) && node.getValue())) {
                        throw new IllegalStateException("Ultimate permission delivery failed");
                    }
                    n += 3;
                    commandSender.sendMessage("BMSBP TEST PASS Ultimate start=" + n5 + " savedXP=123 => level=" + r2.getLvl(TEST) + ", xp=" + r2.getExp(TEST) + "; Premium and marker saved; retry gives no additional XP");
                    this.ledger.set(this.root((String)object5), null);
                    this.saveLedger();
                    try (Connection connection = dataSource.getConnection();
                         PreparedStatement preparedStatement = connection.prepareStatement("DELETE FROM " + r2.getTable() + " WHERE Nome=?");){
                        preparedStatement.setString(1, TEST);
                        preparedStatement.executeUpdate();
                    }
                }
                Object object8 = this.ledger.getConfigurationSection("orders");
                ArrayList<String> arrayList2 = new ArrayList<String>();
                if (object8 != null) {
                    for (String string4 : object8.getKeys(false)) {
                        object5 = this.root(string4);
                        if (!TEST.equals(this.ledger.getString((String)object5 + ".name")) || !"QUEUED".equals(this.ledger.getString((String)object5 + ".state")) || !List.of("premium", "xp").contains(this.ledger.getString(object5 + ".product"))) continue;
                        arrayList2.add(string4);
                    }
                }
                if (!arrayList2.isEmpty()) {
                    try (Connection connection = dataSource.getConnection();
                         Object object9 = connection.prepareStatement("INSERT INTO " + r2.getTable() + " (Nome,Livello,Esperienza) VALUES (?,1,0)");){
                        object9.setString(1, TEST);
                        object9.executeUpdate();
                    }
                    for (Object object9 : arrayList2) {
                        this.deliver((String)object9, player);
                    }
                    long l3 = this.total(TEST);
                    for (String string5 : arrayList2) {
                        this.deliver(string5, player);
                    }
                    if (this.total(TEST) != l3) {
                        throw new IllegalStateException("Website replay granted twice");
                    }
                    if (arrayList2.stream().anyMatch(string -> !"DONE".equals(this.ledger.getString(this.root((String)string) + ".state")))) {
                        throw new IllegalStateException("Queued website delivery not completed");
                    }
                    object5 = this.earned.db.getConnection();
                    try {
                        if (this.earned.used((Connection)object5, TEST_UUID, this.earned.window(Instant.now())) != 0L) {
                            throw new IllegalStateException("Paid delivery consumed earned allowance");
                        }
                    }
                    finally {
                        if (object5 != null) {
                            object5.close();
                        }
                    }
                    commandSender.sendMessage("BMSBP WEBSITE TEST PASS persisted offline orders=" + arrayList2.size() + "; replay idempotent; earned cap untouched");
                    n += 3;
                    object5 = dataSource.getConnection();
                    try (PreparedStatement preparedStatement = object5.prepareStatement("DELETE FROM " + r2.getTable() + " WHERE Nome=?");){
                        preparedStatement.setString(1, TEST);
                        preparedStatement.executeUpdate();
                    }
                    finally {
                        if (object5 != null) {
                            object5.close();
                        }
                    }
                }
                int n8 = this.earned.test();
                n += n8;
                commandSender.sendMessage("BMSBP EARNED CAP TEST PASS checks=" + n8);
                int n9 = this.choices.test();
                commandSender.sendMessage("BMSBP CHOICE TEST PASS checks=" + n9);
                commandSender.sendMessage("BMSBP SELFTEST PASS checks=" + (n += n9) + "; total XP=203940; earned XP cap and choice boundaries verified; all paid levels=" + l + " Shards; no real player changed");
                if (user == null || arrayList == null) break block171;
                user.data().clear();
                object4 = arrayList.iterator();
                while (object4.hasNext()) {
                    object3 = (Node)object4.next();
                    user.data().add((Node)object3);
                }
                LuckPermsProvider.get().getUserManager().saveUser(user).join();
                LuckPermsProvider.get().getUserManager().cleanupUser(user);
            }
            if ((object4 = (Object)this.ledger.getConfigurationSection("orders")) != null) {
                object3 = new ArrayList(object4.getKeys(false)).iterator();
                while (object3.hasNext()) {
                    object2 = (String)object3.next();
                    if (!TEST.equals(this.ledger.getString(this.root((String)object2) + ".name"))) continue;
                    this.ledger.set(this.root((String)object2), null);
                }
            }
            this.saveLedger();
            object3 = dataSource.getConnection();
            try {
                object2 = object3.prepareStatement("DELETE FROM " + r2.getTable() + " WHERE Nome=?");
                try {
                    object2.setString(1, TEST);
                    object2.executeUpdate();
                    break block172;
                }
                finally {
                    if (object2 != null) {
                        object2.close();
                    }
                }
            }
            finally {
                if (object3 != null) {
                    object3.close();
                }
            }
            catch (Throwable throwable) {
                Object object10;
                Object object11;
                if (user != null && arrayList != null) {
                    user.data().clear();
                    object11 = arrayList.iterator();
                    while (object11.hasNext()) {
                        object10 = (Node)object11.next();
                        user.data().add((Node)object10);
                    }
                    LuckPermsProvider.get().getUserManager().saveUser(user).join();
                    LuckPermsProvider.get().getUserManager().cleanupUser(user);
                }
                if ((object11 = this.ledger.getConfigurationSection("orders")) != null) {
                    for (Object object12 : new ArrayList(object11.getKeys(false))) {
                        if (!TEST.equals(this.ledger.getString(this.root((String)object12) + ".name"))) continue;
                        this.ledger.set(this.root((String)object12), null);
                    }
                }
                this.saveLedger();
                object10 = dataSource.getConnection();
                try {
                    Object object12;
                    object12 = object10.prepareStatement("DELETE FROM " + r2.getTable() + " WHERE Nome=?");
                    try {
                        object12.setString(1, TEST);
                        object12.executeUpdate();
                    }
                    finally {
                        if (object12 != null) {
                            object12.close();
                        }
                    }
                }
                finally {
                    if (object10 != null) {
                        object10.close();
                    }
                }
                throw throwable;
            }
        }
    }
}

