from pathlib import Path
import sys,json,zipfile,hashlib,datetime,time
from zoneinfo import ZoneInfo
sys.path.insert(0,'G:/CodexWork/store-prices-cosmetics-20261202')
from panel_access import panel as p
R=Path('G:/CodexWork/battlepass-weekly-choices-20261202');A=R/'after';B=R/'before'
files=[f.relative_to(A).as_posix() for f in A.rglob('*') if f.is_file()]
for f in files:
 assert p.read('/'+f)==(B/f).read_bytes(),'Live file changed: '+f
p.call('POST','/power',json={'signal':'stop'});print('Clean stop requested for consistent database backup',flush=True)
for _ in range(25):
 state=p.call('GET','/resources').json()['attributes']['current_state']
 if state=='offline':break
 time.sleep(2)
else:raise RuntimeError('Server did not stop; no files changed')
stamp=datetime.datetime.now(ZoneInfo('Asia/Dhaka')).strftime('%Y%m%d-%H%M%S');backup=R/('battlepass-before-weekly-choices-'+stamp+'.zip')
with zipfile.ZipFile(backup,'w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
 for f in files:z.write(B/f,f)
 for f in ['plugins/AnotherLevelBattlePass/database.sqlite','plugins/BMSBattlePass/deliveries.yml','plugins/AnotherLevelBattlePass/config.yml','plugins/AnotherLevelBattlePass/exptable.yml']:
  data=p.read('/'+f);dest=B/f;dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(data);z.writestr(f,data)
 z.write(B/'luckperms-before-monthly.json.gz','luckperms-before-monthly.json.gz')
 z.writestr('RESTORE.txt','Restore the six changed original files and restart. Old native Battle Pass JAR is unchanged. Native progress DB snapshot is included but do not restore it for config-only rollback after players have earned new progress. LuckPerms export precedes monthly Premium expiry handling. New reward ownership database did not exist before this install.')
p.write('/BMS_Backups/'+backup.name,backup.read_bytes());manifest={'backup_pc':str(backup),'backup_server':'/BMS_Backups/'+backup.name,'files':{}}
for f in files:
 data=(A/f).read_bytes();p.write('/'+f,data);manifest['files'][f]=hashlib.sha256(data).hexdigest();print('Installed',f,flush=True)
(R/'install-manifest.json').write_text(json.dumps(manifest,indent=2));p.call('POST','/power',json={'signal':'start'});print('Consistent backup verified on PC/backend; started BMS New',flush=True)
