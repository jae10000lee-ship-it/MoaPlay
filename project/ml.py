from pathlib import Path
import concurrent.futures as cf,subprocess,zipfile,xml.etree.ElementTree as ET,shutil
base=Path("build/ml")
base.mkdir(exist_ok=True,parents=True)
def fetch(g,n,v,ext):
    path=g.replace('.','/')+'/'+n+'/'+v+'/'+n+'-'+v+'.'+ext
    dst=base/path.split('/')[-1]
    if dst.exists():return dst
    mirrors=['https://dl.google.com/dl/android/maven2/','https://dl.google.com/android/maven2/','https://maven.aliyun.com/repository/google/'] if g.startswith(('com.google.android','com.google.mlkit','com.google.firebase','androidx')) else ['https://repo.maven.apache.org/maven2/','https://repo1.maven.org/maven2/','https://maven.aliyun.com/repository/central/']
    for host in mirrors:
        if subprocess.run(['curl','-fsL','--max-time','18',host+path,'-o',str(dst)]).returncode==0:return dst
    dst.unlink(missing_ok=True)
    raise Exception(path)
def deps(x):
    g,n,v=x
    try:
        pom=ET.parse(fetch(g,n,v,"pom"))
        ext=pom.findtext('{*}packaging','jar')
        f=fetch(g,n,v,ext)
        out=[]
        for dep in pom.findall('./{*}dependencies/{*}dependency'):
            group,name,ver=[dep.findtext('{*}'+k,'') for k in ('groupId','artifactId','version')]
            if dep.findtext('{*}scope')=='test' or dep.findtext('{*}optional')=='true':continue
            if not group.startswith(('com.google.firebase','com.google.android','com.google.mlkit','javax.inject')):continue
            out.append((group,name,ver.strip('[]')))
        return out,f
    except Exception as e:print('FAILED',e,flush=True);return [],None
todo=[('com.google.mlkit','translate','17.0.3'),('com.squareup.okhttp3','okhttp','3.12.13'),('com.squareup.okio','okio','1.17.5'),('javax.inject','javax.inject','1'),('androidx.core','core','1.9.0'),('androidx.collection','collection','1.1.0'),('androidx.annotation','annotation','1.3.0'),('androidx.lifecycle','lifecycle-common','2.5.1'),('androidx.lifecycle','lifecycle-runtime','2.5.1'),('androidx.arch.core','core-common','2.1.0'),('androidx.arch.core','core-runtime','2.1.0'),('androidx.versionedparcelable','versionedparcelable','1.1.1'),('androidx.concurrent','concurrent-futures','1.1.0'),('com.google.guava','listenablefuture','1.0')]
seen=set()
out=base/'out';shutil.rmtree(out,ignore_errors=True);out.mkdir()
with cf.ThreadPoolExecutor(14) as pool:
    while todo:
        seen.update(n for g,n,v in todo)
        nxt={}
        for (g,n,v),(children,f) in zip(todo,pool.map(deps,todo)):
            if not f:continue
            if f.suffix=='.aar':
                z=zipfile.ZipFile(f)
                z.extractall(out/n)
                shutil.copy(out/n/'classes.jar',out/(n+'.jar'))
            else:shutil.copy(f,out/(n+'.jar'))
            for a,b,c in children:
                if b not in seen:nxt[b]=(a,b,c)
        todo=list(nxt.values())
