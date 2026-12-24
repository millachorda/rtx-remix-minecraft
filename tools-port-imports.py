# Rewrites imports of classes that only MOVED package in 26.3 (same simple name, unique match).
import re,os,sys,zipfile,collections
JAR,LOG,ROOT=sys.argv[1:4]
names=[n[:-6] for n in zipfile.ZipFile(JAR).namelist() if n.endswith('.class') and '$' not in n and (n.startswith('net/minecraft/') or n.startswith('com/mojang/'))]
by=collections.defaultdict(list)
for n in names: by[n.split('/')[-1]].append(n.replace('/','.'))
RENAME={'ResourceLocation':'net.minecraft.resources.Identifier'}
log=open(LOG,encoding='utf-8',errors='replace').read()
missing=set(re.findall(r'symbol:\s+class (\w+)',log))
moved={}
for c in missing:
    if c in RENAME: moved[c]=RENAME[c]
    elif len(by.get(c,[]))==1: moved[c]=by[c][0]
print('movidas:',len(moved),'| sin equivalente directo:',sorted(c for c in missing if c not in moved))
changed=0
for d,_,fs in os.walk(ROOT):
    for f in fs:
        if not f.endswith('.java'): continue
        p=os.path.join(d,f); s=open(p,encoding='utf-8').read(); o=s
        for c,fq in moved.items():
            s=re.sub(r'^import\s+[\w.]+\.'+c+r';',f'import {fq};',s,flags=re.M)
            if c in RENAME: s=re.sub(r'\b'+c+r'\b',fq.split('.')[-1],s)
        if s!=o: open(p,'w',encoding='utf-8',newline='').write(s); changed+=1
print('archivos cambiados:',changed)
