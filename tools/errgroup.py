import re,collections,sys
s=open(sys.argv[1],encoding='utf-8',errors='replace').read().replace(chr(92),'/')
files=collections.Counter(re.findall(r'versions/26\.3/(\S+?)\.java:\d+: error',s))
dirs=collections.Counter()
for f,n in files.items():
    p=f.split('/'); dirs['/'.join(p[-3:-1])]+=n
for d,n in dirs.most_common(): print(f'{n:5}  {d}')
print(len(files),'files', sum(files.values()),'errors')
open(sys.argv[2],'w').write('\n'.join(f'{n} {f}' for f,n in files.most_common()))
