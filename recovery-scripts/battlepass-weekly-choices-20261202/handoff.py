from pathlib import Path
import yaml,json,zipfile,collections,datetime
from zoneinfo import ZoneInfo
R=Path('G:/CodexWork/battlepass-weekly-choices-20261202');A=R/'after';D=Path('G:/BMS-Claude/handoff')
cfg=yaml.safe_load((A/'plugins/BMSBattlePass/config.yml').read_text());src=yaml.safe_load((A/'plugins/AnotherLevelBattlePass/expsources.yml').read_text());plan=json.loads((R/'reward-plan.json').read_text());manifest=json.loads((R/'install-manifest.json').read_text())
catalog={}
if (R/'reward-catalog.yml').exists():catalog=yaml.safe_load((R/'reward-catalog.yml').read_text())
xp={'mining':cfg['mining'],'mobs':src['sources']['mob-kill']['entities'],'fishing':cfg['fishing'],'farming':cfg['farming'],'playtime':{'xp':2,'seconds':300,'movement-required':True}}
payload={'version':'2.1.2-XP-price','server':'BMS New','reward-revision':plan.get('revision'),'pass':cfg['pass'],'pass-id':cfg['season-id'],'reward-season-id':cfg['reward-season-id'],'xp-total-level1-to100':203940,'next-level-formula':'100 + 40 * (L - 1)','cumulative-to-level-formula':'100 * (L - 1) + 20 * (L - 1) * (L - 2)','xp-limit':cfg['xp-limit'],'xp-rewards':xp,'choice-rewards':cfg['choice-rewards'],'reward-tracks':plan,'choice-catalog':catalog,'prices':{'premium-shards':600,'premium-taka':300,'ultimate-shards':1000,'ultimate-taka':500,'next-level-shards':'ceil(required_xp * 5 / 100)','all-paid-levels-shards':10197},'six-hour-example':{'mining-2h':3304,'combat-2h':3820,'fishing-1h':330,'custom-farming-1h':600,'playtime':144,'total':8198,'assumptions-not-measured':True}}
(D/'BMS-BATTLE-PASS-WEBSITE-DATA-20261202.json').write_text(json.dumps(payload,ensure_ascii=False,indent=2),encoding='utf-8')
def group_lines(values):
 groups=collections.defaultdict(list)
 for name,amount in values.items():
  if amount>0:groups[amount].append(name)
 return '\n'.join(f'- **{amount} XP:** '+', '.join(names)+'.' for amount,names in sorted(groups.items()))
mining={k.replace('_ORE','').replace('ANCIENT_DEBRIS','Ancient Debris').replace('_',' ').title():v for k,v in cfg['mining']['vanilla'].items() if not k.startswith('DEEPSLATE_')};mining.update(Mythril=20,Argent=24,Malachite=30)
mobnames={k.replace('_',' ').title():v for k,v in src['sources']['mob-kill']['entities'].items()}
index={(x['track'],x['level']):x['rewards'] for x in plan['rows']}
def goods(items):return '; '.join(str(x['amount'])+' × '+x['name'] for x in items)
rows='\n'.join(f'- **Level {level}:** Free — {goods(index[("free",level)])}. Premium — {goods(index[("premium",level)])}.' for level in range(1,101))
totals=''
for track in ['free','premium']:
 totals+='\n**'+track.title()+(' (additional to Free)' if track=='premium' else '')+'**\n\n'
 for name,value in plan['totals'][track].items():totals+=f'- {value:,} × {name.split(":",1)[1]}.\n'
choices_example='''choice-rewards:
  premium_90_cosmetic:
    enabled: true
    level: 90
    premium-required: true
    entries:
      cosmetic:
        categories: [COSMETIC]
        count: 1
        max-price-shards: 400
        ownership: SEASON
  example_combination:
    enabled: false
    level: 75
    premium-required: true
    entries:
      first:
        categories: [COSMETIC, NAME_TAG]
        count: 1
        max-price-shards: 300
        ownership: PASS_END
      second:
        categories: [PET, MOUNT, NAME_COLOR]
        count: 2
        max-price-shards: ALL
        ownership: SEASON
'''
text=f'''# Claude-ready handoff: current BMS New Battle Pass

Updated 3 December 2026, Bangladesh time. **This file supersedes all earlier Battle Pass XP/reward prompts in this chat.** Codex handles the backend; Claude should update the website and its guide/calculators/reward previews to this data. Do not reapply earlier ore XP, low-XP examples, legacy Rare/Legendary keys, or the previous seasonal pass wording.

## Paste-ready task for Claude

Read this entire handoff and `G:/BMS-Claude/handoff/BMS-BATTLE-PASS-WEBSITE-DATA-20261202.json`. Update the website served at `http://localhost:8801/#guide/battlepass`, the Battle Pass shop page, level calculator, Free/Premium reward previews, command delivery configuration and relevant guides to match the installed BMS New backend. Use the level-by-level rewards below exactly; do not infer extra keys, Shards, free choices or prices. Check the actual website product records before changing commercial XP-pack prices; backend delivery amounts and the website's price are separate. Preserve unrelated website pages and test the result. The backend work is already done; do not restore old server files.

Likely frontend sources currently include `bp.js`, `guide-more.js`, `guide-rewards.js` and `tools/guide-src/mkrewards.py`; inspect actual repo files rather than guessing. The live `bp.js` references product IDs `bp_premium`, `bp_ultimate`, `bp_exp_100`, `bp_exp_1000`, `bp_exp_10000`.

## Latest reward revision — original progression rebuilt

This handoff now contains the stronger, original-based reward revision. It replaces the earlier repetitive low-value bundles. Every level retains the original material/equipment bundle, with economy money proportionally adjusted to the approved track budgets; obsolete coins and old keys are removed. Current keys, modest claim-block bonuses and the four choice milestones are added to that foundation.

- Free total: **700,000 economy money + 100 Shards**, plus all listed items, 4 current crate keys, 4 random custom-enchantment books, 500 claim blocks and 2 choices.
- Premium total **in addition to Free**: **1,300,000 economy money + 200 Shards**, plus all listed items, 9 current crate keys, 10 random custom-enchantment books, 1,000 claim blocks and 2 choices.
- Combined completion with Premium: **2,000,000 economy money + 300 Shards**, plus both tracks' items and choices. Economy money is the server's soft currency; it is not taka and has no claimed cash exchange rate. Only Shards use 2 Shards = 1 taka for store price display.
- Original ordinary item bundles are retained except the latest item progression adjustments below; money follows the original relative progression, apportioned in whole 100-money increments to the exact new budgets, including late-pass netherite items, beacons, shulker boxes and elytra where listed. No Dragon Fossil/Dark Metal/Star Metal crafting materials are added.
- Shards appear every 5 levels. Free amounts per reward across level bands 1–20 / 21–40 / 41–60 / 61–80 / 81–100: **3 / 4 / 5 / 6 / 7**. Premium amounts: **6 / 8 / 10 / 12 / 14**.
- Free books: level 40 SIMPLE, 60 UNIQUE, 80 ELITE, 100 ULTIMATE. Premium books at every 10th level: SIMPLE at 10/20, UNIQUE at 30/40, ELITE at 50/60, ULTIMATE at 70/80, LEGENDARY at 90/100.
- An item bundle is the reward; do not show only its first item in website previews. Display economy money, Shards, items, books, keys and choices together.
- Existing progress and claim history are preserved. Already-claimed levels do not become claimable again and no automatic retroactive compensation is issued. Show these as the current reward definitions, without promising previous claimants another delivery.
- This revision changes only the native reward-definition file. All XP, weekly limits, pass dates, choice configuration and commercial prices from the prior implementation remain in force.

## Latest item progression update — 3 December

This section overrides earlier elytra/fireworks/early-netherite reward definitions. Use the complete level list and JSON in this handoff; do not restore old item placement.

- Only **one elytra**, at **Premium level 100**. Premium level 95 instead gives **2 enchanted golden apples**.
- **No firework rockets** remain in either track. The former 64 rockets at Premium 95 become **64 experience bottles**; the former 64 rockets at Premium 100 become **2 shulker boxes**.
- **No ancient debris, netherite scrap, netherite ingots or other netherite rewards before level 50**.
- Premium ancient debris moves: **4 from 20→50; 2 from 26→56; 4 from 30→60; 2 from 31→61; 2 from 36→66; 2 from 41→71; 2 from 46→76**.
- Premium netherite scrap moves: **2 from 25→55; 4 from 40→70**. Premium netherite ingot: **1 from 45→75**. Existing rewards at level 50+ remain; moved items are added to their later bundles.
- Early ancient-debris slots receive **2 diamonds per debris removed**. Premium 25 receives **16 experience bottles** instead of 2 scrap; Premium 40 receives **32 experience bottles** instead of 4 scrap. Premium 45 receives **1 shulker box** instead of its ingot.
- Affected icons and early-tier names reflect their new items. Show the complete reward bundle in website previews, including any moved item added at level 50+.
- Free **100 Shards / 700,000 money** and Premium additional **200 Shards / 1,300,000 money** are unchanged. **13 keys, 14 books, 1,500 claim blocks and four choices combined** are unchanged. Duration is **Full Season — until server reset**, weekly limit **35,000**, and the cosmetic/pet filter still excludes items priced exactly 400 Shards.
- Existing claim history is preserved; no duplicate claim or automatic retroactive replacement is promised for previously claimed rewards.
- Backup before this item update: PC `{manifest.get('item-update-backup-pc', 'See manifest')}`; server `{manifest.get('item-update-backup-server', 'See manifest')}`.

## Full-season Battle Pass lifecycle — latest instruction

- Public duration wording: **Full Season — until server reset**. Do not show a fixed number of days, countdown, calendar deadline or claim deadline.
- Players may earn XP and claim any unlocked, unclaimed Free/Premium reward at any time during the server season. There is no separate timed claiming window.
- Backend `pass.mode: SEASON`, `pass.auto-advance: false`. Both bridge and native automatic rollover are disabled. Existing pass ID `{cfg['season-id']}`, active file and progress table are preserved.
- Premium access lasts for the server season; the bridge no longer attaches a timed expiry in SEASON mode. Existing positive direct Premium nodes are normalized without a timed expiry when the player is synchronized.
- At the actual server reset, staff must reset the active pass/progress/claims and BP purchase entitlement state as part of that season reset. Restarting/reloading alone does not reset progress.
- The native plugin requires an end-date field. The internal far-future date in the config is a compatibility value, not a public season-end date or claim deadline. The bridge's SEASON lifecycle explicitly ignores timed expiry. Do not display the raw internal date on the website.
- `%bmsbp_pass_end%` now displays **Until server reset**. `%bmsbp_pass_days_remaining%` displays **Full Season** for compatibility; do not build a countdown from it.
- Level 1 → 100 still needs **203,940 XP**. XP to advance from current level L: **100 + 40 × (L − 1)**. Cumulative XP to level L: **100 × (L − 1) + 20 × (L − 1) × (L − 2)**.
- Latest backups: PC `{manifest.get('season-update-backup-pc', 'See manifest')}`; server `{manifest.get('season-update-backup-server', 'See manifest')}`.

## Earned XP limit

```yaml
xp-limit:
  mode: WEEKLY
  weekly: 35000
  daily: 8500
  timezone: Asia/Dhaka
  week-start: MONDAY
```

- Active mode: **WEEKLY, 35,000 earned XP per player**, shared by mining, mobs, fishing, custom farming and playtime.
- Resets **Monday at 00:00 Bangladesh time**. No daily limit is active in WEEKLY mode. The 8,500 setting is the standby value used if mode becomes DAILY.
- DAILY, WEEKLY and NONE are supported. Editing values then running `bmsbp reload` activates them. Existing daily earning records are retained, so switching modes does not erase already tracked XP.
- Partial award example: at 34,995 earned XP, an award worth 20 gives only **5**. Further earned XP stops until reset; gameplay, normal Minecraft XP, items and drops continue.
- Reconnects and restarts do not reset allowances. Unused allowance does not roll into later weeks. Weekly history spans pass transitions within the same week.
- **Purchased XP, paid level upgrades and Ultimate are outside this earned-XP cap.** Staff/native direct XP commands also bypass it; do not describe it as a cap on all possible progress.
- Counters and earned Battle Pass progression are committed atomically in the native SQLite database, inside the native per-player task queue. Native duplicate activity listeners are disabled; the bridge handles all listed sources.
- Player command: `/bmsbp limit`. Live menu placeholders: `%bmsbp_limit_mode%`, `%bmsbp_limit_max%`, `%bmsbp_limit_used%`, `%bmsbp_limit_remaining%`, `%bmsbp_limit_reset%`, `%bmsbp_pass_id%`, `%bmsbp_pass_end%`, `%bmsbp_pass_days_remaining%`.

## Full XP reward list

### Mining XP, per ore block

{group_lines(mining)}

Regular and deepslate variants match. Mythril and Malachite internal names remain unchanged; Argent uses internal `silver` IDs. Fortune increases drops, not Battle Pass XP. Natural supported ores only: placing and breaking ores is not an XP source. No ore generation, loot or Forge recipes were changed.

### Mob XP, per eligible player kill

{group_lines(mobnames)}

The player must be credited as killer; ordinary spawner mobs are excluded. Only listed mobs award XP. A custom boss using one of these entity types gets that entity-type award; no separate dungeon/boss-completion reward was added. Witch and Wither are different; the listed boss is Wither.

### Fishing, farming and playtime

- **6 XP:** Normal fish, ordinary junk or treasure from one successful fishing-rod catch.
- **10 XP:** One custom fish. This is the total award, not 6+10; native/custom duplicate notifications for the same catch are reconciled.
- **4 XP:** One manually harvested mature custom crop, including premium crop variants.
- Farming ceiling: **80 XP per player per clock minute** (20 rewarded mature crops at this rate). This is an existing farming throttle doubled with the crop reward, separate from the weekly limit. Its short in-memory minute counter resets on reconnect; weekly allowance does not.
- **2 XP every five minutes**, with the existing movement requirement. Up to **144 XP over six hours**. Movement detection is not a guarantee against every AFK method.
- Vanilla crop harvesting, unlisted blocks, crafting, placement, PvP, failed catches and immature custom crops do not award Battle Pass XP. Omit zero-XP rows in the public reward lists.

## Progression guidance for the website

Show activity XP rates and the **35,000 weekly earned-XP limit**. Do not publish a fixed completion deadline or promise a fixed number of play days. The maximum level requires **203,940 XP**, which spans six weekly allowance allocations when starting with zero progress and no purchased XP. This is not a guarantee about elapsed time: starting reset-week position, activity and paid progress affect completion.

## Four configurable choice rewards

- **Free level 90:** One gradient name colour of the player's choice. All eligible gradient colours, no price ceiling. Non-gradient solid colours are excluded for this entry.
- **Free level 100:** One name tag of the player's choice, no price ceiling.
- **Premium level 90:** One cosmetic strictly below **400 Shards / 200 taka**.
- **Premium level 100:** One pet **or** mount strictly below **400 Shards / 200 taka**. One selection total across both categories, not one of each.
- No choice reward at level 50.
- Exactly 400 Shards is excluded by a strict-below-400 rule. Prices come from the actual shop debit/config, not from guessed item names or website screenshots.
- Already-owned items do not consume a choice. Empty eligible lists do not consume a choice. A confirmation screen precedes selection. Choices are final once selected; no repeat replacement feature was added.
- A reward can contain multiple entries; each entry can allow any combination of COSMETIC, PET, MOUNT, NAME_TAG and NAME_COLOR, with independent count, ceiling and ownership mode. Categories within one entry are alternatives; multiple entries give separate choices. `ALL` removes the ceiling for that entry.
- Current catalogue counts: **16 eligible gradient colours, 18 name tags, 95 cosmetics below 400 Shards, 6 pets/mounts below 400 Shards**. The six budget-qualified entries are Ender Clam, Bear, Black Bear, Polar Bear, Clot the Creaking and Elk; all are in the current Pet shop section. No dedicated Mount-section product is strictly below 400 Shards at current prices. Raising the limit or using ALL exposes more choices; no shop prices were changed.
- These are actual item permissions, not Shard credit. No Shards are charged for selection, and no shop stock is consumed. The player equips/summons through the normal cosmetic/pet/name UI afterward.
- Players open `/bpchoices`, the Battle Pass shop's Reward Choices button, or the level-90/100 reward command. Existing level and Premium checks are enforced server-side. Direct menu access cannot bypass them.

### Ownership modes and deletion-based season reset

- **SEASON** (current default; alias PERMANENT): selected access remains until the server's season reset. It is **not lifetime ownership**. It is independent of weekly XP resets.
- **PASS_END:** follows the active pass end. With the current full-season lifecycle, use SEASON ownership for season-reset rewards; do not advertise a timed expiry. Fixed-date PASS_END templates are relevant only if timed mode is deliberately restored later.
- Unused choices must be selected while that pass is active; unused selection opportunities do not carry to the next pass.
- Ownership and spent choices are stored only in **`/plugins/BMSBattlePass/reward-choices.db`**. LuckPerms grants carry the `bms-bp-reward` context, which is active only while its database record is valid.
- At season reset: stop BMS New, back up that database, delete **that database only**, then start BMS New. This clears BP-issued ownership and choice history. Do not delete LuckPerms, BMSNameTags, rank rewards or the native Battle Pass database just to clear these choices.
- Old scoped LP nodes are inactive without their database records and are pruned on login/reload. Separately purchased and rank-issued permissions are preserved. Expired BP cosmetics/pets and selected BP tags/colours are cleared when no separate access remains.
- Deleting the database mid-pass also clears spent-choice records, allowing still-eligible players to choose again; perform the reset at the intended season boundary.
- No database was deleted during this task.

### Example configurable combinations

```yaml
{choices_example}```

Current exact definitions are included in the configuration ZIP and website JSON. Preserve IDs once a pass is active: changing a reward or entry ID creates a different claim identity.

## Complete reward tracks

Premium rewards below are **additional to Free**. Premium owners claim both tracks through `/bp`; rewards are not automatically granted merely by reaching a level. Choice entries unlock by level/access and are selected through `/bpchoices`.

All old `mc coin`/Rare/Legendary key reward commands have been removed. Only three current virtual key IDs are used:

- Wyrmrest: `bms_eagle_ascendant`.
- Umbral Forge: `bms_dark_loyal`.
- Astral Vault: `bms_imperial_drakegoat`.

Random enchantment rewards are real AE books from SIMPLE, UNIQUE, ELITE, ULTIMATE or LEGENDARY groups. Command: `ae giverandombook {{player}} {{group}} 1`, verified against the installed command's usage and [official AE command documentation](https://ae.advancedplugins.net/general-information/commands-permissions). Installed AE orbs expand enchantment slots; they are not random-book rewards, so books were used for the requested fallback.

### Track totals
{totals}

### Every level, 1–100

{rows}

## Prices and website delivery

- Premium: **600 Shards / 300 taka**.
- Ultimate: **1,000 Shards / 500 taka**, Premium plus up to 30 levels from the current level, capped at 100, once per server season. Already-Premium users may buy it. At level 100 it adds no levels.
- Instant next level in-game: **ceil(required XP ×5 /100) Shards**; 1→100 via these purchases totals **10,197 Shards / 9,900 taka**.
- XP-pack amounts remain 100, 1,000 and 10,000 XP. The current local frontend references **100 XP = 5 taka**; verify actual product API/checkout records before changing prices. Codex did not change commercial XP-pack pricing. **Do not restore older 2-taka-per-100-XP assumptions.**
- `required_exp / 25` is not the current level-skip price formula. Use current level × 4 for in-game skips.

Recommended console commands for website delivery, on **BMS New**:

```text
bmsbp premium {{player}} {{order_id}}
bmsbp ultimate {{player}}
bmsbp addexp {{player}} 100 {{order_id}}
bmsbp addexp {{player}} 1000 {{order_id}}
bmsbp addexp {{player}} 10000 {{order_id}}
```

- These website commands **do not charge in-game Shards**. The website already collected payment. Do not use `bmsbp buy` for website orders.
- Use the website's stable unique order ID, containing letters, digits, `_` or `-` (up to 80 characters), for Premium and XP deliveries. Reusing it returns the same delivery without crediting twice; reusing it for a different player/product/amount is rejected. Omitting the ID is supported for admins but cannot deduplicate website retries.
- Ultimate already deduplicates by player and active pass; this command takes only the player argument. The website still must record the completed order itself.
- Online deliveries apply immediately after profile checks. Offline deliveries persist as QUEUED and apply after that player logs in. Console reports order ID/state. A successful panel HTTP request alone does not prove item delivery; distinguish QUEUED, DONE and errors.
- Offline orders are bound to their original season/pass ID. Unfulfilled orders from a prior season remain for staff review/refund rather than being silently delivered to a different season. Do not show an invented countdown before checkout.
- Native `bpa addexp {{player}} amount` still works for online admin use and bypasses the earned cap. It rejects offline names and has no order-ID deduplication. Use the bridge commands above for website orders.
- Direct `lp user {{player}} permission set al.battlepass.premium true` is still accepted. In SEASON mode it grants current season access without a timed expiry. The bridge Premium command is preferred for queued/idempotent website delivery.

## Admin configuration and commands

```text
bmsbp limit WEEKLY 35000
bmsbp limit DAILY 8500
bmsbp limit NONE 0
bmsbp reload
bmsbp xprates
bmsbp catalog
bmsbp selftest
```

Only one mode is active. Switching mode preserves recorded earnings, so WEEKLY→DAILY does not manufacture a fresh empty allowance. Current active mode must remain WEEKLY/35000 unless the owner changes it.

`bmsbp xpset mining on|off`, `bmsbp xpset normalfish N`, `customfish N`, `customcrop N`, `vanillacrop N`, `playtime N`, and `bmsbp xpset mob ENTITY N` save editable whole-number values and make automatic config backups. XP-setting changes activate immediately. After manual file edits, use `bmsbp reload`.

- Main config: `/plugins/BMSBattlePass/config.yml`.
- Mob/playtime numeric values: `/plugins/AnotherLevelBattlePass/expsources.yml`. Its native source `enabled` switches stay off because the bridge owns and caps those activities. Do not re-enable duplicate native sources.
- Staff permission: `bms.battlepass.admin` (default op). Regular users can open `/bpchoices` and view `/bmsbp limit` without that staff permission.
- Earned counters: native SQLite `database.sqlite`, table `bms_bp_earned_daily`; rows record UUID/date/pass and cap usage spans all rows in the active weekly/daily window.
- Website-independent public catalogue snapshot: `/plugins/BMSBattlePass/reward-catalog.yml`, refreshed with `bmsbp catalog`; it contains product metadata and eligibility counts, not private player grants.
- Reward database: `/plugins/BMSBattlePass/reward-choices.db` (the owner's deletion-based season reset target).
- Paid delivery journal: `/plugins/BMSBattlePass/deliveries.yml`; preserve it across normal restarts/reloads so retries stay idempotent.
- Counter, ownership and native player data are separate concerns. Full-season mode does not automatically reset any of them. Plan each part of the actual server season reset and back it up first.

## Latest currency adjustment backup

The final owner-approved budget is Free **100 Shards + 700,000 money**, Premium **200 Shards + 1,300,000 money additional to Free**. All items, 13 keys, 14 books, claim blocks and choices stay unchanged from the valuable rebuild. Previously claimed levels remain claimed; this does not rerun claims or recalculate already delivered currency.

- PC backup before currency adjustment: `{manifest.get('currency-adjustment-backup-pc', 'See install manifest')}`.
- Server backup: `{manifest.get('currency-adjustment-backup-server', 'See install manifest')}`.
- Currency-only validation and reload evidence are included as `reward-currency-validation.txt` in the bundle.

## Reward rebuild backup and validation

- PC backup of the immediately preceding reward definition and report inputs: `{manifest.get('reward-rebuild-backup-pc', 'See install manifest')}`.
- Server backup: `{manifest.get('reward-rebuild-backup-server', 'See install manifest')}`.
- This revision was applied using `bpa reload` followed by `bmsbp reload`. No server-wide restart, player progress reset, claim reset or test reward delivery to a real player was needed.
- All 200 reward definitions and pass references are checked; item quantities follow the latest progression section; money and Shards match the approved 700,000/1,300,000 and 100/200 track totals, key/choice/claim-block totals are preserved, obsolete coin commands are absent and new Shard/book totals are validated. The rebuild validation report is included in the bundle.

## Full-season update validation

The current backend is **BMSBattlePass 2.1.1-ultimate-price**. This update adds explicit season lifecycle handling, disables timed rollover and Premium expiry in season mode, changes the public placeholders, sets 35,000 weekly XP and removes fixed-duration menu text. Rewards, XP curve, per-activity rates, earned history and claims remain intact. See `full-season-validation.txt` in the bundle for current runtime checks. Earlier test counts below are historical tests of the same cap/choice/delivery functionality.

## Verification and scope

**50 backend checks passed**, including three website receipt tests: offline Premium/XP receipts survived an actual backend restart, replayed order IDs did not create duplicates, and delivery did not consume the earned allowance. The final configuration also passed all **47 core checks** after the readable menu labels and DAILY/WEEKLY mode switch test. Live PAPI placeholders were checked. Backend test log is attached in the configuration bundle. Tests use isolated server-side profiles; no real player's money or inventory is used. Backend cap persistence/partial awards/mode switching/reset boundaries, native XP carry, scoped reward ownership, price filtering, level/Premium gating, duplicate selections and reset preservation of separate ownership are exercised. A separate real-client GUI/physical mining/fishing run is not claimed as completed.

The core AnotherLevelBattlePass plugin JAR, rank plugin, shop prices, resource pack, proxy, ore spawning and Forge crafting are unchanged. XP/reward tracks, pass window, bridge JAR/config and Battle Pass menu are updated. BMS_CURRENT is untouched. Backup before changes:

- PC: `{manifest['backup_pc']}`.
- Backend: `{manifest['backup_server']}`.
- Full LuckPerms export before monthly expiry handling is inside the backup ZIP and at `/plugins/LuckPerms/bms-bp-before-monthly-20261202.json.gz`.

Deliverables: this prompt, `BMS-BATTLE-PASS-WEBSITE-DATA-20261202.json`, `BMS-BATTLE-PASS-REWARDS-20261202.txt`, and `BMS-BATTLE-PASS-WEEKLY-CHOICES-CONFIGS-20261202.zip` in `G:/BMS-Claude/handoff/`.
'''
(D/'CLAUDE-BATTLE-PASS-COMPLETE-20261202.md').write_text(text,encoding='utf-8')
(D/'BMS-BATTLE-PASS-REWARDS-20261202.txt').write_text('BMS NEW — FREE AND PREMIUM REWARDS\nPremium rewards add to Free. Choice permissions last until season reset by default.\n\n'+rows.replace('**','')+'\n\nTRACK TOTALS\n'+totals.replace('**',''),encoding='utf-8')
(D/'CLAUDE-UPDATE-BATTLEPASS-COMPLETE.txt').write_text('Read G:/BMS-Claude/handoff/CLAUDE-BATTLE-PASS-COMPLETE-20261202.md and G:/BMS-Claude/handoff/BMS-BATTLE-PASS-WEBSITE-DATA-20261202.json. Update all website Battle Pass guides, reward previews, level calculators and delivery commands to this installed backend. The handoff supersedes every earlier Battle Pass prompt, includes all 200 rewards and XP rates, and explains the 35,000 weekly limit, full-season pass and season-owned choice rewards. Keep unrelated pages and actual commercial product prices unchanged unless verification shows a mismatch. Test both tracks, the four choice milestones and the full-season wording. Do not change backend files; Codex owns that part.\n',encoding='utf-8')
with zipfile.ZipFile(D/'BMS-BATTLE-PASS-WEEKLY-CHOICES-CONFIGS-20261202.zip','w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
 for f in A.rglob('*'):
  if f.is_file():z.write(f,f.relative_to(A).as_posix())
 for f in (R/'src').glob('*.java'):z.write(f,'source/'+f.name)
 for f in ['install-manifest.json','tests.log','reward-catalog.yml','reward-plan.json','reward-rebuild-validation.txt','reward-currency-validation.txt','pass-window-validation.txt','item-progression-validation.txt','full-season-validation.txt']:
  if (R/f).exists():z.write(R/f,f)
 for name in ['CLAUDE-BATTLE-PASS-COMPLETE-20261202.md','BMS-BATTLE-PASS-WEBSITE-DATA-20261202.json','BMS-BATTLE-PASS-REWARDS-20261202.txt','CLAUDE-UPDATE-BATTLEPASS-COMPLETE.txt']:
  z.write(D/name,name)
print('Wrote complete Claude prompt, all 200 reward rows, website JSON and configuration bundle')
