from pathlib import Path
import yaml,json,subprocess,zipfile,datetime
R=Path('G:/CodexWork/battlepass-weekly-choices-20261202');B=R/'before';A=R/'after';old=Path('G:/CodexWork/battlepass-new-20261202')
def dump(f,obj):
 p=A/f;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(yaml.safe_dump(obj,allow_unicode=True,sort_keys=False,width=160),encoding='utf-8')
cfg=yaml.safe_load((B/'plugins/BMSBattlePass/config.yml').read_text());cfg['mining']['enabled']=True
ore={}
for name,xp in {'COAL_ORE':2,'COPPER_ORE':2,'REDSTONE_ORE':2,'IRON_ORE':4,'LAPIS_ORE':4,'GOLD_ORE':7,'EMERALD_ORE':8,'DIAMOND_ORE':16}.items():ore[name]=xp;ore['DEEPSLATE_'+name]=xp
ore.update(NETHER_GOLD_ORE=2,NETHER_QUARTZ_ORE=2,ANCIENT_DEBRIS=24);cfg['mining']['vanilla']=ore
cfg['mining']['custom']={f'bms_minerals/{name}_{suffix}':xp for name,xp in [('mythril',20),('silver',24),('malachite',30)] for suffix in ['ore','ore_deepslate']}
cfg['farming'].update({'vanilla-xp':0,'custom-xp':4,'max-xp-per-minute':80});cfg['fishing'].update({'normal-xp':6,'custom-xp':10})
cfg['reward-season-id']='season-2026'
cfg['pass']={'start':'2026-12-01T18:00:00Z','end':'2026-12-31T18:00:00Z','duration-days':30,'auto-advance':True,'active-file':'battlepass.yml','progress-table':'battlepass'}
cfg['xp-limit']={'mode':'WEEKLY','weekly':60000,'daily':8500,'timezone':'Asia/Dhaka','week-start':'MONDAY'}
cfg['earned-sources']={'mobs':True,'playtime':True}
cfg['choice-rewards']={}
for reward,level,premium,categories,limit,gradient in [('free_90_colour',90,False,['NAME_COLOR'],'ALL',True),('free_100_tag',100,False,['NAME_TAG'],'ALL',False),('premium_90_cosmetic',90,True,['COSMETIC'],400,False),('premium_100_pet_mount',100,True,['PET','MOUNT'],400,False)]:
 cfg['choice-rewards'][reward]={'enabled':True,'level':level,'premium-required':premium,'entries':{'choice':{'categories':categories,'count':1,'max-price-shards':limit,'ownership':'SEASON','gradient-only':gradient}}}
cfg['choice-rewards']['disabled_combination_example']={'enabled':False,'level':75,'premium-required':True,'entries':{'first':{'categories':['COSMETIC','NAME_TAG'],'count':1,'max-price-shards':300,'ownership':'PASS_END'},'second':{'categories':['PET','MOUNT','NAME_COLOR'],'count':2,'max-price-shards':'ALL','ownership':'SEASON'}}}

friendly={'free_90_colour':'Free - Gradient Name Colour','free_100_tag':'Free - Name Tag','premium_90_cosmetic':'Premium - Cosmetic','premium_100_pet_mount':'Premium - Pet or Mount','disabled_combination_example':'Example - Combined Choices'}
choice_labels={}
for key,value in cfg['choice-rewards'].items():
 if len(value.get('entries',{}))==1:value['entries']={'Choose one':next(iter(value['entries'].values()))}
 choice_labels[friendly.get(key,key)]=value
cfg['choice-rewards']=choice_labels
dump('plugins/BMSBattlePass/config.yml',cfg)
sources=yaml.safe_load((B/'plugins/AnotherLevelBattlePass/expsources.yml').read_text());mob={}
for group,xp in [('SLIME',2),('MAGMA_CUBE',4),('ZOMBIE HUSK DROWNED SKELETON STRAY BOGGED SPIDER CAVE_SPIDER',10),('CREEPER PHANTOM',14),('ENDERMAN GUARDIAN',18),('BLAZE SHULKER',22),('WITHER_SKELETON GHAST BREEZE',30),('PIGLIN_BRUTE',40),('ELDER_GUARDIAN',80),('WARDEN',200),('WITHER',300),('ENDER_DRAGON',500)]:
 for name in group.split():mob[name]=xp
sources['sources']['mob-kill']['entities']=mob;sources['sources']['mob-kill']['default-exp']=0;sources['sources']['mob-kill']['enabled']=False
sources['sources']['playtime'].update({'enabled':False,'interval':300,'exp':2,'require-movement':True})
sources['sources']['block-break']['enabled']=False;sources['sources']['fishing']['enabled']=False
dump('plugins/AnotherLevelBattlePass/expsources.yml',sources)
active=yaml.safe_load((B/'plugins/AnotherLevelBattlePass/BattlePass/battlepass.yml').read_text());active['date']['start-date']=cfg['pass']['start'];active['date']['end-date']='2026-12-31T17:59:59Z'
dump('plugins/AnotherLevelBattlePass/BattlePass/battlepass.yml',active)
from rewards import build as build_rewards
rewards=build_rewards()
dump('plugins/AnotherLevelBattlePass/Rewards/battlepass.yml',rewards)
menu=yaml.safe_load((B/'plugins/PixelProfiler/shops/market/premiums/battlepass.yml').read_text());items=menu['items'];items['filler']['slots']=[('28-29' if s=='28-30' else s) for s in items['filler']['slots']]
items['reward_choices']={'slot':30,'material':'CHEST','display_name':'&bBattle Pass Reward Choices','lore':['&7Choose cosmetics, pets, mounts, tags or colours.','&7Unlocks at the configured pass level.','&7No Shards are charged.','&7Open to view available and locked choices.'],'left_click_commands':['[player] bpchoices']}
items['battlepass_info']['lore']=[line for line in items['battlepass_info']['lore'] if not any(t in line for t in ['Mining and vanilla','Fish:','Mature custom crops:','Crop XP limit:','Earn XP from mobs'])]+['&7Earn XP from mining, mobs, fishing and custom crops.','&7Earned XP limit: &f%bmsbp_limit_max% / %bmsbp_limit_mode%','&7Used: &f%bmsbp_limit_used% &7| Remaining: &f%bmsbp_limit_remaining%','&7Reset: &f%bmsbp_limit_reset%','&7Fish: &f6 normal / 10 custom XP','&7Mature custom crops: &f4 XP','&7Crop XP limit: &f80 per minute','&7Pass length: &f30 days | %bmsbp_pass_days_remaining% days left']
for key in ['ultimate_pass','premium_pass']:
 item=items[key];item['lore']=[s.replace('One purchase per season.','One purchase per 30-day pass.').replace('Seasonal Pass Track','Monthly Pass Track') for s in item['lore']]
dump('plugins/PixelProfiler/shops/market/premiums/battlepass.yml',menu)
build=R/'build';build.mkdir(exist_ok=True);plugin=yaml.safe_load((Path('G:/CodexWork/battlepass-low-XP-20261202')/'build/plugin.yml').read_text());plugin['version']='2.0.2-weekly-choices';plugin['depend']=list(set(plugin['depend']+['PlaceholderAPI']));plugin['commands']['bpchoices']={'description':'Choose unlocked Battle Pass rewards'};plugin['softdepend']=list(set(plugin.get('softdepend',[])+['HMCCosmetics','MCPets','BMSNameTags','LPC-Pro']))
(build/'plugin.yml').write_text(yaml.safe_dump(plugin,sort_keys=False));(build/'config.yml').write_bytes((A/'plugins/BMSBattlePass/config.yml').read_bytes())
cp=str(R/'reference/plugins/PlaceholderAPI-2.12.3.jar')+';'+';'.join(str(old/'before/plugins'/f) for f in ['AnotherLevelBattlepass-premium-2.2.6-paper.jar','ItemsAdder_5.0.0-beta-5.jar','CustomCrops-3.6.58.jar','CustomFishing-2.3.28.jar'])+';'+(old/'classpath.txt').read_text()
args=['-encoding','UTF-8','-cp',cp,'-d',str(build)]+[str(f) for f in (R/'src').glob('*.java')];af=R/'javac.args';af.write_text('\n'.join(json.dumps(s) for s in args));subprocess.run(['C:/Program Files/Java/jdk-25.0.2/bin/javac.exe','@'+str(af)],check=True)
with zipfile.ZipFile(A/'plugins/BMSBattlePass.jar','w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
 for f in build.rglob('*'):
  if f.is_file():z.write(f,f.relative_to(build).as_posix())
print('Prepared monthly pass, weekly limits, reward choices and compiled plugin')
