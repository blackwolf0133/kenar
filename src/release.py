"""Publish a Kenar update to github.com/blackwolf0133/kenar.

  python3 release.py --notes "Yeni özellik" ["Bir not daha" ...] [--apk]

Without --apk only the web content (screens, features) ships: phones pick it up
silently, no install needed. With --apk the Android shell is rebuilt too (bump
versionCode in proj/AndroidManifest.xml first) and phones are offered the APK.
"""
import argparse, datetime, hashlib, json, os, re, shutil, subprocess, zipfile

ROOT = '/home/claude/android'
REPO = '/home/claude/kenar'
UPD = f'{REPO}/update'
RAW = 'https://raw.githubusercontent.com/blackwolf0133/kenar/main/update/'
# shipped in every web bundle; big unchanged libraries stay inside the APK
WEB_FILES = ['index.html', 'build.txt', 'fonts/fonts.css']


def sh(cmd, **kw):
    print('$', cmd)
    subprocess.run(cmd, shell=True, check=True, **kw)


def sha(path):
    return hashlib.sha256(open(path, 'rb').read()).hexdigest()


def manifest_version():
    m = open(f'{ROOT}/proj/AndroidManifest.xml').read()
    return int(re.search(r'versionCode="(\d+)"', m).group(1)), re.search(r'versionName="([^"]+)"', m).group(1)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--notes', nargs='+', required=True)
    ap.add_argument('--apk', action='store_true')
    a = ap.parse_args()

    os.makedirs(UPD, exist_ok=True)
    feed_path = f'{UPD}/latest.json'
    feed = json.load(open(feed_path)) if os.path.exists(feed_path) else {}
    code, name = manifest_version()

    # next build number: YYYYMMDDNN
    today = datetime.date.today().strftime('%Y%m%d')
    prev = int(feed.get('web', {}).get('build', 0))
    n = prev % 100 + 1 if str(prev).startswith(today) else 1
    build = int(f'{today}{n:02d}')
    os.environ['KENAR_BUILD'] = str(build)
    sh(f'python3 {ROOT}/make_assets.py')

    if a.apk:
        old = feed.get('apk', {}).get('versionCode', 0)
        if code <= old:
            raise SystemExit(f'versionCode {code} must be greater than published {old}: edit proj/AndroidManifest.xml')
        sh(f'bash {ROOT}/build.sh')
        for f in os.listdir(UPD):
            if f.endswith('.apk'):
                os.remove(f'{UPD}/{f}')
        apk_name = f'Kenar-{name}.apk'
        shutil.copy(f'{ROOT}/out/Kenar.apk', f'{UPD}/{apk_name}')
        feed['apk'] = {'versionCode': code, 'versionName': name, 'url': RAW + apk_name,
                       'sha256': sha(f'{UPD}/{apk_name}'), 'size': os.path.getsize(f'{UPD}/{apk_name}'),
                       'notes': a.notes, 'date': datetime.date.today().isoformat()}

    for f in os.listdir(UPD):
        if f.startswith('web-') and f.endswith('.zip'):
            os.remove(f'{UPD}/{f}')
    zname = f'web-{build}.zip'
    with zipfile.ZipFile(f'{UPD}/{zname}', 'w', zipfile.ZIP_DEFLATED) as z:
        for f in WEB_FILES:
            z.write(f'{ROOT}/proj/assets/www/{f}', f)
    min_native = code if a.apk else feed.get('web', {}).get('minNative', code)
    feed['web'] = {'build': build, 'minNative': min_native, 'url': RAW + zname, 'sha256': sha(f'{UPD}/{zname}'),
                   'size': os.path.getsize(f'{UPD}/{zname}'), 'notes': a.notes,
                   'date': datetime.date.today().isoformat()}
    json.dump(feed, open(feed_path, 'w'), ensure_ascii=False, indent=1)

    # keep the source in the repo so any later session can rebuild
    src = f'{REPO}/src'
    shutil.rmtree(src, ignore_errors=True)
    shutil.copytree(f'{ROOT}/proj', f'{src}/android', ignore=shutil.ignore_patterns('assets'))
    os.makedirs(f'{src}/web', exist_ok=True)
    shutil.copy('/home/claude/app/index.html', f'{src}/web/index.html')
    for f in ('make_assets.py', 'build.sh', 'release.py', 'make_demo.py'):
        p = f'{ROOT}/{f}' if os.path.exists(f'{ROOT}/{f}') else f'/home/claude/app/{f}'
        if os.path.exists(p):
            shutil.copy(p, f'{src}/{f}')

    msg = f"Kenar {name} · içerik {build}\n\n" + '\n'.join('- ' + x for x in a.notes) + \
          "\n\nCo-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>\nClaude-Session: https://claude.ai/code/session_01Eor27AwjQ1425yWzkJpn8R"
    open('/tmp/kenar_msg.txt', 'w').write(msg)
    sh('git add -A && git -c user.name="Kenar" -c user.email="noreply@anthropic.com" commit -q -F /tmp/kenar_msg.txt && '
       'git -c push.negotiate=true push -q origin main', cwd=REPO)
    print(json.dumps(feed, ensure_ascii=False, indent=1))


if __name__ == '__main__':
    main()
