import sys,zipfile,struct,re
JAR,AT=sys.argv[1:3]
def parse(b):
    cp=[None]; i=10; n=struct.unpack('>H',b[8:10])[0]; k=1
    while k<n:
        t=b[i]
        if t==1: l=struct.unpack('>H',b[i+1:i+3])[0]; cp.append(b[i+3:i+3+l].decode('utf-8','replace')); i+=3+l
        elif t in(3,4): cp.append(None); i+=5
        elif t in(5,6): cp+= [None,None]; i+=9; k+=1
        elif t==7: cp.append(None); i+=3
        elif t in(8,16,19,20): cp.append(None); i+=3
        elif t in(9,10,11,12,17,18): cp.append(None); i+=5
        elif t==15: cp.append(None); i+=4
        k+=1
    i+=6; ic=struct.unpack('>H',b[i:i+2])[0]; i+=2+2*ic; out=set()
    for _ in range(2):
        c=struct.unpack('>H',b[i:i+2])[0]; i+=2
        for _ in range(c):
            nm=cp[struct.unpack('>H',b[i+2:i+4])[0]]; ds=cp[struct.unpack('>H',b[i+4:i+6])[0]]; ac=struct.unpack('>H',b[i+6:i+8])[0]; i+=8
            out.add(nm); out.add(nm+ds)
            for _ in range(ac): l=struct.unpack('>I',b[i+2:i+6])[0]; i+=6+l
    return out
z=zipfile.ZipFile(JAR); names=set(z.namelist())
for line in open(AT,encoding='utf-8'):
    s=line.split('#')[0].strip()
    if not s: continue
    p=s.split(); cls=p[1].replace('.','/'); mem=p[2] if len(p)>2 else None
    if cls+'.class' not in names: print('NO CLASS  ',s); continue
    if mem and mem not in parse(z.read(cls+'.class')): print('NO MEMBER ',s)
