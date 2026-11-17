#!/usr/bin/env python3
"""Build dependency-free, local-preview instrumentation using an installed SDK.

Requires a successful debug app build and its local preview keystore. Does not
install, launch, change any device, or access iOS. Outputs are always isolated.
"""
from __future__ import annotations
import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import signal
import subprocess
import zipfile


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--sdk', type=Path, required=True)
    p.add_argument('--jdk', type=Path, required=True)
    p.add_argument('--app-build', type=Path, required=True)
    p.add_argument('--debug-keystore', type=Path, required=True)
    p.add_argument('--output', type=Path, required=True)
    a=p.parse_args()
    root=Path(__file__).resolve().parent.parent
    sdk,jdk,out,app,key=[x.resolve() for x in (a.sdk,a.jdk,a.output,a.app_build,a.debug_keystore)]
    build=json.loads((app/'build-evidence.json').read_text())
    if build['status']!='PASSED' or build['variant']!='debug': p.error('Requires a passed debug app build.')
    if out.exists() or not key.is_file(): p.error('Output must be new and preview keystore must exist.')
    apk=app/build['apk']['file']
    if hashlib.sha256(apk.read_bytes()).hexdigest()!=build['apk']['sha256']: p.error('App artifact changed after verification.')
    out.mkdir(parents=True); logs=out/'logs'; logs.mkdir()
    bt=sdk/'build-tools/36.0.0'; android=sdk/'platforms/android-36/android.jar'
    env=dict(os.environ); env['JAVA_HOME']=str(jdk); env['PATH']=str(jdk/'bin')+os.pathsep+env.get('PATH',''); env['JAVA_OPTS']='-Xmx512m'
    def source_hashes():
        paths=list((root/'tests/android').rglob('*'))+[Path(__file__).resolve()]
        return {str(x.relative_to(root)):hashlib.sha256(x.read_bytes()).hexdigest() for x in sorted(paths) if x.is_file()}
    report={'started_at_utc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'status':'RUNNING','steps':[],
            'source_before':source_hashes(),'target_apk_sha256':build['apk']['sha256'],'scope':'Instrumentation package build; test execution is separate.'}
    def persist(): (out/'instrumentation-build-evidence.json').write_text(json.dumps(report,indent=2)+'\n')
    def cancel(signum,frame): raise KeyboardInterrupt('Cancelled by signal '+str(signum))
    signal.signal(signal.SIGINT,cancel); signal.signal(signal.SIGTERM,cancel)
    def run(label,argv):
        print(label,flush=True); interrupted=False
        with (logs/(label+'.log')).open('x') as stream:
            proc=subprocess.Popen([str(x) for x in argv],cwd=root,env=env,stdout=stream,stderr=subprocess.STDOUT,start_new_session=True)
            try: code=proc.wait(timeout=90)
            except (subprocess.TimeoutExpired,KeyboardInterrupt) as error:
                interrupted=isinstance(error,KeyboardInterrupt); code=130 if interrupted else 124
                try: os.killpg(proc.pid,signal.SIGTERM)
                except ProcessLookupError: pass
                try: proc.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    try: os.killpg(proc.pid,signal.SIGKILL)
                    except ProcessLookupError: pass
                    proc.wait(timeout=3)
        text=(logs/(label+'.log')).read_text(errors='replace'); print(text[-6000:],flush=True)
        report['steps'].append({'label':label,'exit_code':code,'log':str((logs/(label+'.log')).relative_to(out))}); persist()
        if interrupted: raise KeyboardInterrupt(label+' cancelled')
        if code: raise RuntimeError(label+' failed: '+str(code))
        return text
    persist()
    try:
        classes=out/'classes'; classes.mkdir(); dex=out/'dex'; dex.mkdir()
        sources=sorted((root/'tests/android').rglob('*.java'))
        if not sources: raise RuntimeError('No instrumentation source.')
        run('compile',[jdk/'bin/javac','-J-Xmx256m','--release','17','-encoding','UTF-8','-classpath',str(android)+os.pathsep+str(app/'classes.jar'),'-d',classes,*sources])
        classjar=out/'tests.jar'
        with zipfile.ZipFile(classjar,'x',compression=zipfile.ZIP_DEFLATED) as z:
            for f in sorted(classes.rglob('*.class')): z.write(f,f.relative_to(classes).as_posix())
        run('dex',[bt/'d8','--release','--min-api','26','--lib',android,'--classpath',app/'classes.jar','--output',dex,classjar])
        unsigned=out/'instrumentation-unsigned.apk'
        run('manifest',[bt/'aapt2','link','-I',android,'--manifest',root/'tests/android/AndroidManifest.xml','--min-sdk-version','26','--target-sdk-version','36','-o',unsigned])
        with zipfile.ZipFile(unsigned,'a',compression=zipfile.ZIP_DEFLATED) as z:
            for f in sorted(dex.glob('*.dex')): z.write(f,f.name)
        aligned=out/'instrumentation-aligned.apk'
        run('align',[bt/'zipalign','-p','4',unsigned,aligned])
        testapk=out/'Luma-Tangle-Android-tests.apk'
        run('sign',[bt/'apksigner','sign','--ks',key,'--ks-key-alias','androiddebugkey','--ks-pass','pass:android','--key-pass','pass:android','--out',testapk,aligned])
        targetcert=run('target-certificate',[bt/'apksigner','verify','--print-certs',apk])
        testcert=run('test-certificate',[bt/'apksigner','verify','--print-certs',testapk])
        certpattern=r'Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]+)'
        if re.search(certpattern,targetcert).group(1)!=re.search(certpattern,testcert).group(1): raise RuntimeError('Instrumentation certificate differs from target.')
        run('alignment',[bt/'zipalign','-c','-p','4',testapk])
        report['source_after']=source_hashes()
        if report['source_before']!=report['source_after']: raise RuntimeError('Instrumentation source changed during build.')
        report['apk']={'file':testapk.name,'sha256':hashlib.sha256(testapk.read_bytes()).hexdigest(),'bytes':testapk.stat().st_size}
        report['status']='PASSED'
        return 0
    except (Exception,KeyboardInterrupt) as error:
        report['status']='CANCELLED' if isinstance(error,KeyboardInterrupt) else 'FAILED'; report['error']=str(error)
        print(report['status']+': '+str(error),flush=True)
        return 130 if isinstance(error,KeyboardInterrupt) else 1
    finally:
        report['finished_at_utc']=datetime.datetime.now(datetime.timezone.utc).isoformat(); persist()


if __name__=='__main__': raise SystemExit(main())
