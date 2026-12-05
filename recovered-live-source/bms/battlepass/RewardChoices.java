/*
 * Decompiled with CFR 0.152.
 */
package bms.battlepass;

import bms.battlepass.BMSBattlePass;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import com.hibiscusmc.hmccosmetics.user.CosmeticUser;
import com.wikmor.lpcpro.model.PlayerSettings;
import com.wikmor.lpcpro.settings.PlayerSettingsManager;
import com.wikmor.lpcpro.shop.ShopManager;
import fr.nocsy.mcpets.api.MCPetsAPI;
import fr.nocsy.mcpets.data.PetDespawnReason;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.query.QueryOptions;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

final class RewardChoices
implements Listener,
ContextCalculator<Player> {
    static final String CONTEXT = "bms-bp-reward";
    static final Pattern DEBIT = Pattern.compile("(?i)\\bpicurrency\\s+take\\s+\\S+\\s+shard\\s+([0-9]+(?:\\.[0-9]+)?)(?:\\s|$)");
    static final Pattern GRANT = Pattern.compile("(?i)\\blp\\s+user\\s+\\S+\\s+permission\\s+set\\s+(\\S+)\\s+true(?:\\s|$)");
    final BMSBattlePass p;
    final Driver driver;
    final File file;
    final Map<UUID, List<Grant>> access = new ConcurrentHashMap<UUID, List<Grant>>();
    final Map<UUID, List<Grant>> history = new ConcurrentHashMap<UUID, List<Grant>>();
    final Map<UUID, Set<String>> trackedPermissions = new HashMap<UUID, Set<String>>();
    final Set<UUID> testProfiles = new HashSet<UUID>();
    Map<String, Product> catalog = Map.of();
    final Set<String> gradientColors = new HashSet<String>();

    RewardChoices(BMSBattlePass bMSBattlePass) throws Exception {
        this.p = bMSBattlePass;
        this.file = new File(bMSBattlePass.getDataFolder(), "reward-choices.db");
        this.driver = (Driver)Class.forName("org.sqlite.JDBC", true, bMSBattlePass.pass.getClass().getClassLoader()).getConstructor(new Class[0]).newInstance(new Object[0]);
        this.schema();
        this.reload();
        LuckPermsProvider.get().getContextManager().registerCalculator((ContextCalculator)this);
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)bMSBattlePass);
        Bukkit.getScheduler().runTaskTimer((Plugin)bMSBattlePass, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                try {
                    this.sync(player);
                }
                catch (Exception exception) {
                    this.access.remove(player.getUniqueId());
                    bMSBattlePass.getLogger().warning("Reward access refresh failed: " + String.valueOf(exception));
                }
            }
        }, 200L, 200L);
    }

    Connection connect() throws SQLException {
        Connection connection = this.driver.connect("jdbc:sqlite:" + this.file.getAbsolutePath(), new Properties());
        try (Statement statement = connection.createStatement();){
            statement.execute("PRAGMA busy_timeout=5000");
        }
        return connection;
    }

    void schema() throws SQLException {
        try (Connection connection = this.connect();
             Statement statement = connection.createStatement();){
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS grants (id TEXT PRIMARY KEY, uuid TEXT NOT NULL, season TEXT NOT NULL, pass_id TEXT NOT NULL, reward TEXT NOT NULL, entry_id TEXT NOT NULL, slot INTEGER NOT NULL, product TEXT NOT NULL, mode TEXT NOT NULL, expires TEXT NOT NULL, permissions TEXT NOT NULL, UNIQUE(uuid,pass_id,reward,entry_id,slot))");
        }
    }

    static double limit(Object object) {
        if (object != null && object.toString().equalsIgnoreCase("ALL")) {
            return Double.POSITIVE_INFINITY;
        }
        try {
            double d = Double.parseDouble(Objects.toString(object, "400"));
            if (d < 0.0 || !Double.isFinite(d)) {
                throw new IllegalArgumentException();
            }
            return d;
        }
        catch (Exception exception) {
            throw new IllegalArgumentException("Choice max-price-shards must be ALL or a non-negative number");
        }
    }

    static boolean permitted(double d, Object object) {
        return d >= 0.0 && Double.isFinite(d) && d < RewardChoices.limit(object);
    }

    String rewardSeason() {
        return this.p.getConfig().getString("reward-season-id", "season-2026");
    }

    List<Entry> entries() {
        ConfigurationSection configurationSection = this.p.getConfig().getConfigurationSection("choice-rewards");
        ArrayList<Entry> arrayList = new ArrayList<Entry>();
        if (configurationSection == null) {
            return arrayList;
        }
        for (String string2 : configurationSection.getKeys(false)) {
            ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string2);
            if (!configurationSection2.getBoolean("enabled", true)) continue;
            int n = configurationSection2.getInt("level", 100);
            if (n < 1 || n > 100) {
                throw new IllegalArgumentException("Choice reward level must be 1..100");
            }
            ConfigurationSection configurationSection3 = configurationSection2.getConfigurationSection("entries");
            if (configurationSection3 == null) continue;
            for (String string3 : configurationSection3.getKeys(false)) {
                ConfigurationSection configurationSection4 = configurationSection3.getConfigurationSection(string3);
                List<String> list = configurationSection4.getStringList("categories").stream().map(string -> string.toUpperCase(Locale.ROOT)).toList();
                if (list.isEmpty() || list.stream().anyMatch(string -> !List.of("COSMETIC", "PET", "MOUNT", "NAME_TAG", "NAME_COLOR").contains(string))) {
                    throw new IllegalArgumentException("Invalid choice categories");
                }
                int n2 = configurationSection4.getInt("count", 1);
                if (n2 < 1 || n2 > 100) {
                    throw new IllegalArgumentException("Choice count must be 1..100");
                }
                Object object = configurationSection4.get("max-price-shards", (Object)400);
                RewardChoices.limit(object);
                String string4 = configurationSection4.getString("ownership", "SEASON").toUpperCase(Locale.ROOT);
                if (string4.equals("PERMANENT")) {
                    string4 = "SEASON";
                }
                if (!List.of("SEASON", "PASS_END").contains(string4)) {
                    throw new IllegalArgumentException("Ownership must be SEASON or PASS_END");
                }
                arrayList.add(new Entry(string2, string3, n, configurationSection2.getBoolean("premium-required", true), list, n2, object, string4, configurationSection4.getBoolean("gradient-only", false)));
            }
        }
        return arrayList;
    }

    void reload() {
        try {
            this.schema();
            this.entries();
            this.catalog = this.loadCatalog();
            this.access.clear();
            for (Player player : Bukkit.getOnlinePlayers()) {
                this.sync(player);
            }
            this.p.getLogger().info("BP choice catalog=" + this.catalog.size() + " products; entries=" + this.entries().size() + "; ownership season=" + this.rewardSeason());
        }
        catch (Exception exception) {
            this.access.clear();
            throw new IllegalStateException(exception);
        }
    }

    Map<String, Product> loadCatalog() throws Exception {
        File[] fileArray;
        LinkedHashMap<String, Product> linkedHashMap = new LinkedHashMap<String, Product>();
        this.gradientColors.clear();
        File file2 = new File(this.p.getDataFolder().getParentFile(), "PixelProfiler/shops/market/premiums");
        File file3 = new File(file2, "cosmetics");
        File[] fileArray2 = file3.listFiles((file, string) -> string.endsWith(".yml"));
        if (fileArray2 != null) {
            fileArray = fileArray2;
            int n = fileArray.length;
            for (int i = 0; i < n; ++i) {
                File file4 = fileArray[i];
                this.loadShop(file4, "COSMETIC", linkedHashMap);
            }
        }
        if ((fileArray = file2.listFiles((file, string) -> string.startsWith("mcpets_") && string.endsWith(".yml"))) != null) {
            for (File file5 : fileArray) {
                this.loadShop(file5, file5.getName().startsWith("mcpets_companions") ? "PET" : "MOUNT", linkedHashMap);
            }
        }
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)new File(this.p.getDataFolder().getParentFile(), "BMSNameTags/config.yml"));
        for (String string2 : List.of("tags", "name-colors")) {
            File file5;
            file5 = yamlConfiguration.getConfigurationSection(string2);
            if (file5 == null) continue;
            for (String string3 : file5.getKeys(false)) {
                String string4;
                ConfigurationSection configurationSection = file5.getConfigurationSection(string3);
                String string5 = configurationSection.getString("permission", (string2.equals("tags") ? "lpcpro.tag." : "lpcpro.color.") + string3);
                String string6 = string4 = string2.equals("tags") ? "NAME_TAG" : "NAME_COLOR";
                if (string4.equals("NAME_COLOR") && configurationSection.getString("format", "").contains("<gradient:")) {
                    this.gradientColors.add(string4 + ":" + string3);
                }
                ItemStack itemStack = new ItemStack(Optional.ofNullable(Material.matchMaterial((String)configurationSection.getString("material", "NAME_TAG"))).orElse(Material.NAME_TAG));
                linkedHashMap.put(string4 + ":" + string3, new Product(string4 + ":" + string3, string4, RewardChoices.plain(configurationSection.getString("name", string3)), configurationSection.getDouble("price"), List.of(string5), itemStack, "BMSNameTags/config.yml"));
            }
        }
        return Collections.unmodifiableMap(linkedHashMap);
    }

    void loadShop(File file, String string2, Map<String, Product> map) {
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)file);
        ConfigurationSection configurationSection = yamlConfiguration.getConfigurationSection("items");
        if (configurationSection == null) {
            return;
        }
        for (String string3 : configurationSection.getKeys(false)) {
            Object object2;
            Matcher matcher;
            Matcher matcher2;
            String string42;
            ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string3);
            if (configurationSection2 == null) continue;
            double d = 0.0;
            boolean bl = false;
            ArrayList<String> arrayList = new ArrayList<String>();
            for (String string42 : configurationSection2.getStringList("left_click_commands")) {
                matcher2 = DEBIT.matcher(string42);
                if (matcher2.find()) {
                    d += Double.parseDouble(matcher2.group(1));
                    bl = true;
                }
                if (!(matcher = GRANT.matcher(string42)).find()) continue;
                arrayList.add(matcher.group(1));
            }
            if (!bl || arrayList.isEmpty() || string2.equals("COSMETIC") && arrayList.stream().noneMatch(string -> string.toLowerCase(Locale.ROOT).contains("cosmetic"))) continue;
            String string5 = string2 + ":" + ((String)arrayList.getFirst()).toLowerCase(Locale.ROOT);
            string42 = Material.matchMaterial((String)configurationSection2.getString("material", "PAPER"));
            matcher2 = new ItemStack((Material)(string42 == null ? Material.PAPER : string42));
            matcher = matcher2.getItemMeta();
            int n = configurationSection2.getInt("custom-model-data", configurationSection2.getInt("custom_model_data", 0));
            if (n > 0) {
                matcher.setCustomModelData(n);
            }
            matcher2.setItemMeta((ItemMeta)matcher);
            if (string2.equals("COSMETIC")) {
                for (Object object2 : HMCCosmeticsAPI.getAllCosmetics()) {
                    if (!arrayList.contains(object2.getPermission()) || object2.getItem() == null) continue;
                    matcher2 = object2.getItem().clone();
                    break;
                }
            }
            Product product = new Product(string5, string2, RewardChoices.plain(configurationSection2.getString("display_name", string3)), d, List.copyOf(arrayList), (ItemStack)matcher2, file.getPath());
            object2 = map.get(string5);
            if (object2 != null && !(d < object2.price)) continue;
            map.put(string5, product);
        }
    }

    static String plain(String string) {
        return string.replaceAll("\\|[^|]+\\|", "").replaceAll("&#[0-9a-fA-F]{6}", "").replaceAll("[&\u00a7][0-9a-fk-orA-FK-OR]", "").replaceAll("<[^>]+>", "").trim();
    }

    List<Grant> read(UUID uUID) throws SQLException {
        ArrayList<Grant> arrayList = new ArrayList<Grant>();
        try (Connection connection = this.connect();
             PreparedStatement preparedStatement = connection.prepareStatement("SELECT * FROM grants WHERE uuid=?");){
            preparedStatement.setString(1, uUID.toString());
            try (ResultSet resultSet = preparedStatement.executeQuery();){
                while (resultSet.next()) {
                    arrayList.add(new Grant(resultSet.getString("id"), resultSet.getString("season"), resultSet.getString("pass_id"), resultSet.getString("reward"), resultSet.getString("entry_id"), resultSet.getInt("slot"), resultSet.getString("product"), resultSet.getString("mode"), resultSet.getString("expires"), List.of(resultSet.getString("permissions").split("\\n"))));
                }
            }
        }
        return arrayList;
    }

    boolean active(Grant grant) {
        return grant.season.equals(this.rewardSeason()) && (grant.mode.equals("SEASON") || Instant.now().isBefore(Instant.parse(grant.expires)));
    }

    public void calculate(Player player, ContextConsumer contextConsumer) {
        List list = this.access.computeIfAbsent(player.getUniqueId(), uUID -> {
            try {
                return this.read((UUID)uUID).stream().filter(this::active).toList();
            }
            catch (SQLException sQLException) {
                this.p.getLogger().warning("BP choice permissions unavailable: " + sQLException.getMessage());
                return List.of();
            }
        });
        for (Grant grant : list) {
            if (!this.active(grant)) continue;
            contextConsumer.accept(CONTEXT, grant.id);
        }
    }

    void sync(Player player) {
        try {
            List<Grant> list = this.read(player.getUniqueId());
            this.history.put(player.getUniqueId(), list);
            Set set = this.trackedPermissions.computeIfAbsent(player.getUniqueId(), uUID -> new HashSet());
            list.forEach(grant -> set.addAll(grant.permissions));
            List<Grant> list2 = list.stream().filter(this::active).toList();
            this.access.put(player.getUniqueId(), list2);
            LuckPerms luckPerms = LuckPermsProvider.get();
            User user = luckPerms.getUserManager().getUser(player.getUniqueId());
            if (user == null) {
                return;
            }
            HashSet hashSet = new HashSet();
            list2.forEach(grant -> hashSet.add(grant.id));
            boolean bl = false;
            for (Node object : new ArrayList(user.getNodes())) {
                if (!object.getContexts().containsKey(CONTEXT)) continue;
                if (!object.getContexts().getValues(CONTEXT).stream().noneMatch(hashSet::contains)) continue;
                set.add(object.getKey());
                user.data().remove(object);
                bl = true;
            }
            for (Grant grant2 : list2) {
                for (String string : grant2.permissions) {
                    PermissionNode.Builder builder = (PermissionNode.Builder)((PermissionNode.Builder)PermissionNode.builder((String)string).value(true)).withContext(CONTEXT, grant2.id);
                    if (grant2.mode.equals("PASS_END")) {
                        builder.expiry((TemporalAccessor)Instant.parse(grant2.expires));
                    }
                    if (!user.data().add((Node)builder.build()).wasSuccessful()) continue;
                    bl = true;
                }
            }
            if (bl) {
                luckPerms.getUserManager().saveUser(user).join();
            }
            if (!this.testProfiles.contains(player.getUniqueId())) {
                luckPerms.getContextManager().signalContextUpdate((Object)player);
                this.cleanupVisuals(player, set);
            }
        }
        catch (Exception exception) {
            this.access.remove(player.getUniqueId());
            if (!this.testProfiles.contains(player.getUniqueId())) {
                LuckPermsProvider.get().getContextManager().signalContextUpdate((Object)player);
            }
            throw new IllegalStateException(exception);
        }
    }

    void cleanupVisuals(Player player, Set<String> set) {
        PlayerSettingsManager playerSettingsManager;
        Object object;
        CosmeticUser cosmeticUser = HMCCosmeticsAPI.getUser((UUID)player.getUniqueId());
        if (cosmeticUser != null) {
            object = new ArrayList(cosmeticUser.getCosmetics()).iterator();
            while (object.hasNext()) {
                playerSettingsManager = (Cosmetic)object.next();
                if (!set.contains(playerSettingsManager.getPermission()) || player.hasPermission(playerSettingsManager.getPermission())) continue;
                cosmeticUser.removeCosmeticSlot(playerSettingsManager.getSlot());
            }
        }
        if ((object = MCPetsAPI.getActivePet((UUID)player.getUniqueId())) != null && set.contains(object.getPermission()) && !player.hasPermission(object.getPermission())) {
            object.despawn(PetDespawnReason.DONT_HAVE_PERM);
        }
        if (!(playerSettingsManager = PlayerSettingsManager.getInstance()).isReady(player.getUniqueId())) {
            return;
        }
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)new File(this.p.getDataFolder().getParentFile(), "BMSNameTags/config.yml"));
        for (String string : List.of("tags", "name-colors")) {
            ConfigurationSection configurationSection = yamlConfiguration.getConfigurationSection(string);
            if (configurationSection == null) continue;
            for (String string2 : configurationSection.getKeys(false)) {
                ShopManager shopManager;
                boolean bl;
                String string3 = configurationSection.getString(string2 + ".permission", (string.equals("tags") ? "lpcpro.tag." : "lpcpro.color.") + string2);
                if (!set.contains(string3) || player.hasPermission(string3)) continue;
                String string4 = configurationSection.getString(string2 + ".format", "");
                PlayerSettings playerSettings = playerSettingsManager.getSettings(player.getUniqueId());
                if (string.equals("tags") && Objects.equals(playerSettings.getChatTag(), string4)) {
                    playerSettingsManager.setChatTag(player.getUniqueId(), "");
                }
                if (!string.equals("name-colors") || !Objects.equals(playerSettings.getNameColor(), string4) || (bl = (shopManager = ShopManager.getInstance()).getShopItems().stream().anyMatch(shopItem -> shopItem.category == ShopManager.ShopCategory.NAME_COLOR && Objects.equals(shopItem.value, string4) && shopManager.hasItemAccess(player, shopItem)))) continue;
                playerSettingsManager.setNameColor(player.getUniqueId(), "");
            }
        }
    }

    int spent(Player player, Entry entry) throws SQLException {
        return (int)this.read(player.getUniqueId()).stream().filter(grant -> grant.pass.equals(this.p.season()) && grant.reward.equals(entry.reward) && grant.entry.equals(entry.id)).count();
    }

    boolean eligible(Player player, Entry entry) {
        return this.p.passActive() && this.p.pass.getDatabaseManager().getLvl(player.getName()) >= entry.level && (!entry.premium || player.hasPermission("al.battlepass.premium"));
    }

    List<Product> products(Entry entry) {
        return this.catalog.values().stream().filter(product -> entry.categories.contains(product.category) && RewardChoices.permitted(product.price, entry.limit) && (!entry.gradientOnly || this.gradientColors.contains(product.key))).sorted(Comparator.comparing(Product::category).thenComparing(Product::name)).toList();
    }

    ItemStack icon(Material material, String string2, List<String> list) {
        ItemStack itemStack = new ItemStack(material);
        ItemMeta itemMeta = itemStack.getItemMeta();
        itemMeta.setDisplayName(String.valueOf(ChatColor.AQUA) + string2);
        itemMeta.setLore(list.stream().map(string -> String.valueOf(ChatColor.GRAY) + string).toList());
        itemStack.setItemMeta(itemMeta);
        return itemStack;
    }

    Menu menu(Player player, String string, Entry entry, Product product, int n, String string2) {
        Menu menu = new Menu(player, string, entry, product, n);
        menu.inv = Bukkit.createInventory((InventoryHolder)menu, (int)54, (String)string2);
        menu.inv.setItem(49, this.icon(Material.BARRIER, "Close", List.of()));
        menu.actions.put(49, "close");
        return menu;
    }

    void open(Player player) {
        try {
            this.sync(player);
            Menu menu = this.menu(player, "root", null, null, 0, "Battle Pass Reward Choices");
            int n = 0;
            for (Entry entry : this.entries()) {
                if (n >= 45) break;
                int n2 = Math.max(0, entry.count - this.spent(player, entry));
                ArrayList<String> arrayList = new ArrayList<String>(List.of("Level " + entry.level + (entry.premium ? " | Premium" : " | Free"), String.join((CharSequence)", ", entry.categories), "Choices remaining: " + n2, "Price: " + (String)(Double.isInfinite(RewardChoices.limit(entry.limit)) ? "ALL" : "strictly below " + String.valueOf(entry.limit) + " Shards"), entry.mode.equals("SEASON") ? "Owned until season reset" : "Owned until this pass ends", this.eligible(player, entry) ? "Click to choose" : "Not unlocked yet"));
                menu.inv.setItem(n, this.icon(Material.CHEST, entry.reward + " / " + entry.id, arrayList));
                menu.actions.put(n, "entry:" + entry.key());
                ++n;
            }
            player.openInventory(menu.inv);
        }
        catch (Exception exception) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "Reward choices unavailable: " + exception.getMessage());
        }
    }

    void catalog(Player player, Entry entry, int n) {
        try {
            int n2;
            if (!this.eligible(player, entry)) {
                throw new IllegalStateException("Reach level " + entry.level + " with required pass access first");
            }
            if (this.spent(player, entry) >= entry.count) {
                throw new IllegalStateException("All choices from this entry are used");
            }
            Menu menu = this.menu(player, "catalog", entry, null, n, "Choose Your Battle Pass Reward");
            List<Product> list = this.products(entry);
            for (int i = 0; i < 45 && (n2 = n * 45 + i) < list.size(); ++i) {
                Product product = list.get(n2);
                ItemStack itemStack = product.icon.clone();
                ItemMeta itemMeta = itemStack.getItemMeta();
                itemMeta.setDisplayName(String.valueOf(ChatColor.AQUA) + product.name);
                boolean bl = product.permissions.stream().allMatch(arg_0 -> ((Player)player).hasPermission(arg_0));
                itemMeta.setLore(List.of(String.valueOf(ChatColor.GRAY) + product.category, String.valueOf(ChatColor.GRAY) + "Shop value: " + product.price + " Shards", String.valueOf(ChatColor.GRAY) + "No Shards are charged", bl ? String.valueOf(ChatColor.GREEN) + "Already owned" : String.valueOf(ChatColor.YELLOW) + "Click to review selection"));
                itemStack.setItemMeta(itemMeta);
                menu.inv.setItem(i, itemStack);
                menu.actions.put(i, "product:" + product.key);
            }
            if (n > 0) {
                menu.inv.setItem(45, this.icon(Material.ARROW, "Previous", List.of()));
                menu.actions.put(45, "prev");
            }
            if ((n + 1) * 45 < list.size()) {
                menu.inv.setItem(53, this.icon(Material.ARROW, "Next", List.of()));
                menu.actions.put(53, "next");
            }
            menu.inv.setItem(48, this.icon(Material.CHEST, "Reward Entries", List.of()));
            menu.actions.put(48, "root");
            player.openInventory(menu.inv);
        }
        catch (Exception exception) {
            player.sendMessage(String.valueOf(ChatColor.RED) + exception.getMessage());
        }
    }

    void confirm(Player player, Entry entry, Product product) {
        Menu menu = this.menu(player, "confirm", entry, product, 0, "Confirm Battle Pass Choice");
        menu.inv.setItem(13, product.icon.clone());
        menu.inv.setItem(11, this.icon(Material.LIME_CONCRETE, "Confirm " + product.name, List.of("Uses one reward choice", entry.mode.equals("SEASON") ? "Owned until season reset" : "Owned until current pass ends", "No Shards charged")));
        menu.actions.put(11, "claim");
        menu.inv.setItem(15, this.icon(Material.RED_CONCRETE, "Cancel", List.of()));
        menu.actions.put(15, "cancel");
        player.openInventory(menu.inv);
    }

    void claim(Player player, Entry entry, Product product) throws Exception {
        Entry entry3 = this.entries().stream().filter(entry2 -> entry2.key().equals(entry.key())).findFirst().orElseThrow(() -> new IllegalStateException("Reward settings changed; reopen menu"));
        Product product2 = this.catalog.get(product.key);
        if (product2 == null || !this.products(entry3).contains(product2)) {
            throw new IllegalStateException("Item no longer matches this reward");
        }
        if (!this.eligible(player, entry3)) {
            throw new IllegalStateException("Reward is not unlocked");
        }
        if (product2.permissions.stream().allMatch(arg_0 -> ((Player)player).hasPermission(arg_0))) {
            throw new IllegalStateException("Already owned; choice was not used");
        }
        int n = this.spent(player, entry3);
        if (n >= entry3.count) {
            throw new IllegalStateException("No choices remaining");
        }
        String string = UUID.randomUUID().toString();
        try (Connection connection = this.connect();
             PreparedStatement preparedStatement = connection.prepareStatement("INSERT INTO grants VALUES (?,?,?,?,?,?,?,?,?,?,?)");){
            preparedStatement.setString(1, string);
            preparedStatement.setString(2, player.getUniqueId().toString());
            preparedStatement.setString(3, this.rewardSeason());
            preparedStatement.setString(4, this.p.season());
            preparedStatement.setString(5, entry3.reward);
            preparedStatement.setString(6, entry3.id);
            preparedStatement.setInt(7, n);
            preparedStatement.setString(8, product2.key);
            preparedStatement.setString(9, entry3.mode);
            preparedStatement.setString(10, this.p.calendar.end.toString());
            preparedStatement.setString(11, String.join((CharSequence)"\n", product2.permissions));
            preparedStatement.executeUpdate();
        }
        this.sync(player);
        player.sendMessage(String.valueOf(ChatColor.GREEN) + "Battle Pass reward unlocked: " + product2.name);
        this.open(player);
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=false)
    public void click(InventoryClickEvent inventoryClickEvent) {
        InventoryHolder inventoryHolder = inventoryClickEvent.getView().getTopInventory().getHolder();
        if (!(inventoryHolder instanceof Menu)) {
            return;
        }
        Menu menu = (Menu)inventoryHolder;
        inventoryClickEvent.setCancelled(true);
        Object object = inventoryClickEvent.getWhoClicked();
        if (!(object instanceof Player) || !menu.owner.equals((inventoryHolder = (Player)object).getUniqueId()) || inventoryClickEvent.getRawSlot() < 0 || inventoryClickEvent.getRawSlot() >= 54) {
            return;
        }
        object = menu.actions.get(inventoryClickEvent.getRawSlot());
        if (object == null) {
            return;
        }
        try {
            if (((String)object).equals("close")) {
                inventoryHolder.closeInventory();
                return;
            }
            if (((String)object).equals("root")) {
                this.open((Player)inventoryHolder);
                return;
            }
            if (((String)object).startsWith("entry:")) {
                Entry entry = this.entries().stream().filter(arg_0 -> RewardChoices.lambda$click$0((String)object, arg_0)).findFirst().orElseThrow();
                this.catalog((Player)inventoryHolder, entry, 0);
                return;
            }
            if (((String)object).startsWith("product:")) {
                Product product = this.catalog.get(((String)object).substring(8));
                if (product != null) {
                    this.confirm((Player)inventoryHolder, menu.entry, product);
                }
                return;
            }
            if (((String)object).equals("next")) {
                this.catalog((Player)inventoryHolder, menu.entry, menu.page + 1);
                return;
            }
            if (((String)object).equals("prev")) {
                this.catalog((Player)inventoryHolder, menu.entry, menu.page - 1);
                return;
            }
            if (((String)object).equals("cancel")) {
                this.catalog((Player)inventoryHolder, menu.entry, 0);
                return;
            }
            if (((String)object).equals("claim")) {
                this.claim((Player)inventoryHolder, menu.entry, menu.product);
            }
        }
        catch (Exception exception) {
            inventoryHolder.sendMessage(String.valueOf(ChatColor.RED) + "Choice not completed: " + exception.getMessage());
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=false)
    public void drag(InventoryDragEvent inventoryDragEvent) {
        if (inventoryDragEvent.getView().getTopInventory().getHolder() instanceof Menu) {
            inventoryDragEvent.setCancelled(true);
        }
    }

    @EventHandler
    public void loaded(ServerLoadEvent serverLoadEvent) {
        this.reload();
    }

    @EventHandler
    public void join(PlayerJoinEvent playerJoinEvent) {
        Bukkit.getScheduler().runTaskLater((Plugin)this.p, () -> {
            if (playerJoinEvent.getPlayer().isOnline()) {
                this.sync(playerJoinEvent.getPlayer());
            }
        }, 50L);
    }

    void exportCatalog() throws Exception {
        String string;
        YamlConfiguration yamlConfiguration = new YamlConfiguration();
        for (Product record : this.catalog.values()) {
            string = "products." + Base64.getUrlEncoder().withoutPadding().encodeToString(record.key.getBytes(StandardCharsets.UTF_8));
            yamlConfiguration.set(string + ".id", (Object)record.key);
            yamlConfiguration.set(string + ".category", (Object)record.category);
            yamlConfiguration.set(string + ".name", (Object)record.name);
            yamlConfiguration.set(string + ".shards", (Object)record.price);
            yamlConfiguration.set(string + ".permissions", record.permissions);
            yamlConfiguration.set(string + ".gradient", (Object)this.gradientColors.contains(record.key));
        }
        for (Entry entry : this.entries()) {
            string = "entries." + entry.reward + "." + entry.id;
            yamlConfiguration.set(string + ".eligible-count", (Object)this.products(entry).size());
            yamlConfiguration.set(string + ".level", (Object)entry.level);
            yamlConfiguration.set(string + ".premium", (Object)entry.premium);
            yamlConfiguration.set(string + ".categories", entry.categories);
            yamlConfiguration.set(string + ".price-limit", entry.limit);
            yamlConfiguration.set(string + ".ownership", (Object)entry.mode);
        }
        yamlConfiguration.save(new File(this.p.getDataFolder(), "reward-catalog.yml"));
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    int test() throws Exception {
        Object object;
        List<Product> list;
        int n = 0;
        if (!RewardChoices.permitted(399.0, 400) || RewardChoices.permitted(400.0, 400) || !RewardChoices.permitted(10000.0, "ALL") || RewardChoices.permitted(0.0, 0)) {
            throw new IllegalStateException("Choice price boundary");
        }
        n += 4;
        for (Entry object22 : this.entries()) {
            list = this.products(object22);
            if (list.stream().anyMatch(product -> !entry.categories.contains(product.category) || !RewardChoices.permitted(product.price, entry.limit))) {
                throw new IllegalStateException("Choice catalog filter");
            }
            ++n;
        }
        UUID uUID = UUID.randomUUID();
        String string = UUID.randomUUID().toString();
        try {
            list = this.connect();
            try {
                object = list.prepareStatement("INSERT INTO grants VALUES (?,?,?,?,?,?,?,?,?,?,?)");
                try {
                    object.setString(1, string);
                    object.setString(2, uUID.toString());
                    object.setString(3, this.rewardSeason());
                    object.setString(4, "test");
                    object.setString(5, "test");
                    object.setString(6, "test");
                    object.setInt(7, 0);
                    object.setString(8, "test");
                    object.setString(9, "SEASON");
                    object.setString(10, Instant.now().minusSeconds(10L).toString());
                    object.setString(11, "test.bp.choice");
                    object.executeUpdate();
                }
                finally {
                    if (object != null) {
                        object.close();
                    }
                }
            }
            finally {
                if (list != null) {
                    list.close();
                }
            }
            list = this.read(uUID);
            if (list.size() != 1 || !this.active(list.getFirst())) {
                throw new IllegalStateException("Season ownership persistence");
            }
            ++n;
            object = list.getFirst();
            if (this.active(new Grant(((Grant)object).id, ((Grant)object).season, ((Grant)object).pass, ((Grant)object).reward, ((Grant)object).entry, ((Grant)object).slot, ((Grant)object).product, "PASS_END", Instant.now().minusSeconds(1L).toString(), ((Grant)object).permissions))) {
                throw new IllegalStateException("Pass end ownership expiry");
            }
            ++n;
            try (Connection connection = this.connect();
                 PreparedStatement preparedStatement = connection.prepareStatement("DELETE FROM grants WHERE uuid=?");){
                preparedStatement.setString(1, uUID.toString());
                preparedStatement.executeUpdate();
            }
            if (!this.read(uUID).isEmpty()) {
                throw new IllegalStateException("Database reset retains entitlement");
            }
            ++n;
        }
        finally {
            list = this.connect();
            try {
                object = list.prepareStatement("DELETE FROM grants WHERE uuid=?");
                try {
                    object.setString(1, uUID.toString());
                    object.executeUpdate();
                }
                finally {
                    if (object != null) {
                        object.close();
                    }
                }
            }
            finally {
                if (list != null) {
                    list.close();
                }
            }
        }
        return n += this.claimTest();
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    int claimTest() throws Exception {
        Object object;
        Iterator iterator;
        Object object2;
        Object object3;
        String string = "BMSBP_ChoiceTest";
        UUID uUID = UUID.nameUUIDFromBytes(("OfflinePlayer:" + string).getBytes(StandardCharsets.UTF_8));
        String string2 = this.p.pass.getDatabaseManager().getTable();
        DataSource dataSource = this.p.earned.db;
        try (Connection connection = dataSource.getConnection();){
            object3 = connection.prepareStatement("SELECT COUNT(*) FROM " + string2 + " WHERE Nome=?");
            try {
                object3.setString(1, string);
                object2 = object3.executeQuery();
                try {
                    if (object2.next() && object2.getInt(1) > 0) {
                        throw new IllegalStateException("Choice test profile already exists");
                    }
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
        }
        connection = (User)LuckPermsProvider.get().getUserManager().loadUser(uUID, string).join();
        object3 = new ArrayList(connection.getNodes());
        object2 = new AtomicBoolean(true);
        Player player = (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (arg_0, arg_1, arg_2) -> this.lambda$claimTest$0(string, uUID, (AtomicBoolean)object2, (User)connection, arg_0, arg_1, arg_2));
        int n = 0;
        this.testProfiles.add(uUID);
        try {
            PreparedStatement preparedStatement;
            iterator = dataSource.getConnection();
            try {
                object = iterator.prepareStatement("INSERT INTO " + string2 + " VALUES (?,100,0)");
                try {
                    object.setString(1, string);
                    object.executeUpdate();
                }
                finally {
                    if (object != null) {
                        object.close();
                    }
                }
            }
            finally {
                if (iterator != null) {
                    iterator.close();
                }
            }
            iterator = this.entries().stream().filter(entry -> entry.premium && !this.products((Entry)entry).isEmpty()).findFirst().orElseThrow(() -> new IllegalStateException("No selectable reward products to test"));
            object = this.products((Entry)((Object)iterator)).getFirst();
            ((AtomicBoolean)object2).set(false);
            if (((Entry)((Object)iterator)).premium && this.eligible(player, (Entry)((Object)iterator))) {
                throw new IllegalStateException("Premium gating failed");
            }
            ((AtomicBoolean)object2).set(true);
            ++n;
            try (Object object4 = dataSource.getConnection();){
                preparedStatement = object4.prepareStatement("UPDATE " + string2 + " SET Livello=1 WHERE Nome=?");
                try {
                    preparedStatement.setString(1, string);
                    preparedStatement.executeUpdate();
                }
                finally {
                    if (preparedStatement != null) {
                        preparedStatement.close();
                    }
                }
            }
            if (((Entry)((Object)iterator)).level > 1 && this.eligible(player, (Entry)((Object)iterator))) {
                throw new IllegalStateException("Level gating failed");
            }
            object4 = dataSource.getConnection();
            try {
                preparedStatement = object4.prepareStatement("UPDATE " + string2 + " SET Livello=100 WHERE Nome=?");
                try {
                    preparedStatement.setString(1, string);
                    preparedStatement.executeUpdate();
                }
                finally {
                    if (preparedStatement != null) {
                        preparedStatement.close();
                    }
                }
            }
            finally {
                if (object4 != null) {
                    object4.close();
                }
            }
            ++n;
            connection.data().add((Node)((PermissionNode.Builder)PermissionNode.builder((String)"test.bp.separate.purchase").value(true)).build());
            this.claim(player, (Entry)((Object)iterator), (Product)object);
            if (this.spent(player, (Entry)((Object)iterator)) != 1 || this.read(uUID).size() != 1) {
                throw new IllegalStateException("Choice not persisted");
            }
            ++n;
            if (connection.getNodes().stream().noneMatch(node -> node.getContexts().containsKey(CONTEXT)) || !player.hasPermission(((Product)object).permissions.getFirst())) {
                throw new IllegalStateException("Scoped permission missing or ineffective");
            }
            ++n;
            this.access.remove(uUID);
            object4 = new HashSet();
            this.calculate(player, (arg_0, arg_1) -> RewardChoices.lambda$claimTest$4((Set)object4, arg_0, arg_1));
            if (object4.isEmpty() || !player.hasPermission(((Product)object).permissions.getFirst())) {
                throw new IllegalStateException("First-login ownership reload failed");
            }
            ++n;
            if (((Entry)((Object)iterator)).count == 1) {
                boolean bl = false;
                try {
                    this.claim(player, (Entry)((Object)iterator), (Product)object);
                }
                catch (IllegalStateException illegalStateException) {
                    bl = true;
                }
                if (!bl || this.read(uUID).size() != 1) {
                    throw new IllegalStateException("Duplicate selection allowed");
                }
                ++n;
            }
            try (Connection connection = this.connect();
                 PreparedStatement preparedStatement2 = connection.prepareStatement("DELETE FROM grants WHERE uuid=?");){
                preparedStatement2.setString(1, uUID.toString());
                preparedStatement2.executeUpdate();
            }
            this.sync(player);
            if (connection.getNodes().stream().anyMatch(node -> node.getContexts().containsKey(CONTEXT))) {
                throw new IllegalStateException("Reset did not prune scoped permission");
            }
            if (connection.getNodes().stream().noneMatch(node -> node.getKey().equals("test.bp.separate.purchase"))) {
                throw new IllegalStateException("Reset removed separate ownership");
            }
        }
        finally {
            iterator = this.connect();
            try {
                object = iterator.prepareStatement("DELETE FROM grants WHERE uuid=?");
                try {
                    object.setString(1, uUID.toString());
                    object.executeUpdate();
                }
                finally {
                    if (object != null) {
                        object.close();
                    }
                }
            }
            finally {
                if (iterator != null) {
                    iterator.close();
                }
            }
            iterator = dataSource.getConnection();
            try {
                object = iterator.prepareStatement("DELETE FROM " + string2 + " WHERE Nome=?");
                try {
                    object.setString(1, string);
                    object.executeUpdate();
                }
                finally {
                    if (object != null) {
                        object.close();
                    }
                }
            }
            finally {
                if (iterator != null) {
                    iterator.close();
                }
            }
            connection.data().clear();
            iterator = ((ArrayList)object3).iterator();
            while (iterator.hasNext()) {
                object = (Node)iterator.next();
                connection.data().add((Node)object);
            }
            LuckPermsProvider.get().getUserManager().saveUser((User)connection).join();
            LuckPermsProvider.get().getUserManager().cleanupUser((User)connection);
            this.access.remove(uUID);
            this.history.remove(uUID);
            this.trackedPermissions.remove(uUID);
            this.testProfiles.remove(uUID);
        }
        return n += 2;
    }

    private static /* synthetic */ void lambda$claimTest$4(Set set, String string, String string2) {
        if (string.equals(CONTEXT)) {
            set.add(string2);
        }
    }

    private /* synthetic */ Object lambda$claimTest$0(String string, UUID uUID, AtomicBoolean atomicBoolean, User user, Object object, Method method, Object[] objectArray) throws Throwable {
        return switch (method.getName()) {
            case "getName" -> string;
            case "getUniqueId" -> uUID;
            case "hasPermission" -> {
                if (objectArray[0].equals("al.battlepass.premium")) {
                    yield atomicBoolean.get();
                }
                ImmutableContextSet.Builder var10_10 = ImmutableContextSet.builder();
                for (Grant var12_13 : this.access.getOrDefault(uUID, List.of())) {
                    if (!this.active(var12_13)) continue;
                    var10_10.add(CONTEXT, var12_13.id);
                }
                yield user.getCachedData().getPermissionData(QueryOptions.contextual((ContextSet)var10_10.build())).checkPermission(objectArray[0].toString()).asBoolean();
            }
            case "isOnline" -> true;
            case "toString" -> string;
            case "hashCode" -> uUID.hashCode();
            case "equals" -> object == objectArray[0];
            default -> {
                Class<?> var10_11 = method.getReturnType();
                if (var10_11 == Boolean.TYPE) {
                    yield false;
                }
                if (var10_11 == Integer.TYPE) {
                    yield 0;
                }
                yield null;
            }
        };
    }

    private static /* synthetic */ boolean lambda$click$0(String string, Entry entry) {
        return entry.key().equals(string.substring(6));
    }

    record Entry(String reward, String id, int level, boolean premium, List<String> categories, int count, Object limit, String mode, boolean gradientOnly) {
        String key() {
            return this.reward + ":" + this.id;
        }
    }

    record Product(String key, String category, String name, double price, List<String> permissions, ItemStack icon, String source) {
    }

    record Grant(String id, String season, String pass, String reward, String entry, int slot, String product, String mode, String expires, List<String> permissions) {
    }

    static final class Menu
    implements InventoryHolder {
        final UUID owner;
        final String type;
        final Entry entry;
        final Product product;
        final int page;
        Inventory inv;
        final Map<Integer, String> actions = new HashMap<Integer, String>();

        Menu(Player player, String string, Entry entry, Product product, int n) {
            this.owner = player.getUniqueId();
            this.type = string;
            this.entry = entry;
            this.product = product;
            this.page = n;
        }

        public Inventory getInventory() {
            return this.inv;
        }
    }
}

