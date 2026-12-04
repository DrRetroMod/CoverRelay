"""Makes app/src/main/assets/emulators.tsv, which lists the emulators each front end knows and what it calls them.

python3 tools/emulators.py <cocoon.json> <retrohrai platforms folder> <es-de folder>

cocoon.json holds Cocoon's platform files as one object. The ES-DE folder has es_systems.xml and es_find_rules.xml for Android.
Each line is: front end, system, what it calls the emulator, RetroArch core, app packages, readable name.
A front end's emulators are in its own order, so ES-DE's first for a system is its default.
"""
import collections, glob, json, re, sys
import xml.etree.ElementTree as ET

BUILDS = {'ra64': 'com.retroarch.aarch64', 'ra32': 'com.retroarch.ra32', 'ra': 'com.retroarch'}
cocoon, retrohrai, esde = sys.argv[1:4]
rows, core_names = [], collections.defaultdict(collections.Counter)

apps = {
    e.get('name'): [x.text.split('/')[0] for r in e.findall('rule') if r.get('type') == 'androidpackage' for x in r.findall('entry')]
    for e in ET.parse(f'{esde}/es_find_rules.xml').getroot().findall('emulator')
}
for system in ET.parse(f'{esde}/es_systems.xml').getroot().findall('system'):
    for command in system.findall('command'):
        label, core = command.get('label') or '', re.search(r'/cores/(\S+?)_libretro(?:_android)?\.so', command.text)
        emulator = re.search(r'%EMULATOR_([^%]+)%', command.text)
        if core: core_names[core[1]][label] += 1
        packages = [] if core else apps.get(emulator and emulator[1], [])
        if label and (core or packages):
            rows.append(['ESDE', system.findtext('name'), label, core[1] if core else '', ','.join(packages), re.sub(r' \(Standalone\)$', '', label)])

def core_name(core):
    return core_names[core].most_common(1)[0][0] if core in core_names else core

for system, data in json.load(open(cocoon)).items():
    prefix = data.get('idPrefix', system)
    for player in data.get('players') or []:
        if 'retroarch' in player:
            cores = player['retroarch']
            for core in cores if isinstance(cores, list) else [cores]:
                for build in player.get('builds', BUILDS):
                    rows.append(['COCOON', system, f'{prefix}.{build}.{core}', core, BUILDS[build], core_name(core)])
        elif 'app' in player:
            app = player['app'].split('/')[0]
            id = player.get('id') or f'{prefix}.{app}'
            # Some RetroArch cores are listed as apps.
            core = id.split('.')[-1] if app in BUILDS.values() else ''
            rows.append(['COCOON', system, id, core, app, core_name(core) if core else re.sub(r'^\S+ - ', '', player['name'])])

for file in sorted(glob.glob(f'{retrohrai}/*.json')):
    data = json.load(open(file))
    for player in data.get('playerList') or [] if 'platform' in data else []:
        arguments = player['amStartArguments']
        app = re.search(r'-n\s+([^/\s]+)/', arguments)
        core = re.search(r'LIBRETRO\s+(?:\S*/)?(\S+?)(?:_libretro(?:_android)?\.so)?(?:\s|$)', arguments)
        if app:
            name = core_name(core[1]) if core else re.sub(r'^\S+ - ', '', player.get('name') or app[1])
            rows.append(['RETROHRAI', data['platform']['uniqueId'], player['uniqueId'], core[1] if core else '', app[1], name])

seen = set()
with open('app/src/main/assets/emulators.tsv', 'w') as out:
    for row in rows:
        if tuple(row[:3]) not in seen: out.write('\t'.join(x.strip() for x in row) + '\n')
        seen.add(tuple(row[:3]))
