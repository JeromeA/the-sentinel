#!/usr/bin/env python3
"""Stage canonical assets and write a dependency-free Xcode project (Python stdlib only)."""
from pathlib import Path
import argparse
import json
import re
import shutil
import struct
import zlib
import binascii
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
# Development uses canonical shared assets; the distribution owns its own inputs.
STANDALONE = (ROOT / 'assets').is_dir()
ASSETS = ROOT / 'assets' if STANDALONE else ROOT.parent / 'assets'
RULES = ROOT / 'rules' if STANDALONE else ROOT.parent / 'web/src'
AUDIO = ROOT / 'audio' if STANDALONE else ROOT.parent / 'android/audio'
ICON = ROOT / 'app_icon.xml' if STANDALONE else ROOT.parent / 'android/res/drawable/app_icon.xml'
OUT = ROOT / 'build/GameAssets'
NAMES = ('robot', 'sentry', 'tree', 'boulder', 'meanie', 'sentinel', 'sentinel_pedestal')

def png(path, width, height, rgba):
    def chunk(kind, data):
        return struct.pack('>I',len(data))+kind+data+struct.pack('>I',binascii.crc32(kind+data)&0xffffffff)
    rows=b''.join(b'\0'+bytes(rgba[y*width*4:(y+1)*width*4]) for y in range(height))
    path.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',width,height,8,6,0,0,0))
                     +chunk(b'IDAT',zlib.compress(rows))+chunk(b'IEND',b''))

def energy_icons():
    """Decode the canonical indexed atlas and remap its swatches into the game palette."""
    layout=json.loads((ASSETS/'images/icons.json').read_text())
    bank=next(b for b in layout['banks'] if b['layout']=='packed')
    raw=(ASSETS/'images'/bank['file']).read_bytes();offset=8;packed=bytearray();palette=[]
    while offset<len(raw):
        n=struct.unpack_from('>I',raw,offset)[0];kind=raw[offset+4:offset+8];data=raw[offset+8:offset+8+n];offset+=n+12
        if kind==b'IHDR':
            width,height,depth,color,compression,filter_,interlace=struct.unpack('>IIBBBBB',data)
            assert (depth,color,compression,filter_,interlace)==(8,3,0,0,0)
        elif kind==b'PLTE': palette=[tuple(data[i:i+3]) for i in range(0,len(data),3)]
        elif kind==b'IDAT': packed.extend(data)
    scan=zlib.decompress(packed);rows=[];previous=[0]*width
    def paeth(a,b,c):
        p=a+b-c;d=[abs(p-a),abs(p-b),abs(p-c)];return (a,b,c)[d.index(min(d))]
    for y in range(height):
        mode=scan[y*(width+1)];row=[]
        for x,n in enumerate(scan[y*(width+1)+1:(y+1)*(width+1)]):
            left=row[x-1] if x else 0;up=previous[x];corner=previous[x-1] if x else 0
            row.append((n+(0,left,up,(left+up)//2,paeth(left,up,corner))[mode])&255)
        rows.append(row);previous=row
    colors=((0,0,0),(0,39,39),(63,63,63),(0,63,0),(0,31,0),(23,55,23),(63,0,0),(0,15,39),
        (0,63,0),(63,63,0),(39,0,39),(23,47,47),(39,39,63),(31,15,0),(63,63,63),(0,0,23))
    swatches={tuple(rgb):tuple((v<<2)|(v>>4) for v in colors[i])+(255,) for i,rgb in enumerate(bank['palette'])}
    names=[t['name'] for t in layout['tiles']];tw,th=layout['tile_width'],layout['tile_height']
    for name,parts in {'robot':['robot'],'golden_robot':['golden_robot'],
                       'boulder':['boulder_left','boulder_right'],'tree':['tree_left','tree_right']}.items():
        indices=[names.index(p) for p in parts];pixels=[]
        for y in range(th):
            for index in indices:
                for x in range(tw): pixels.extend(swatches[palette[rows[y][index*tw+x]]])
        png(OUT/('energy-'+name+'.png'),tw*len(parts),th,pixels)

def app_icon():
    """Render the existing Android vector icon into Apple's required opaque 1024px PNG."""
    def polygon(data):
        tokens=re.findall(r'[MLHVZ]|\d+',data);points=[];command='';x=y=0;i=0
        while i<len(tokens):
            if tokens[i].isalpha(): command=tokens[i];i+=1
            if command=='Z': break
            value=int(tokens[i]);i+=1
            if command in ('M','L'): x=value;y=int(tokens[i]);i+=1
            elif command=='H': x=value
            elif command=='V': y=value
            else: raise ValueError(command)
            points.append((x*16,y*16))
        return points
    root=ET.parse(ICON).getroot()
    pixels=bytearray(1024*1024*4)
    for path in root:
        points=polygon(path.get('{http://schemas.android.com/apk/res/android}pathData'))
        rgb=bytes.fromhex(path.get('{http://schemas.android.com/apk/res/android}fillColor')[1:])+b'\xff'
        for y in range(1024):
            intersections=[]
            for a,b in zip(points,points[1:]+points[:1]):
                if min(a[1],b[1])<=y+.5<max(a[1],b[1]):
                    intersections.append(a[0]+(y+.5-a[1])*(b[0]-a[0])/(b[1]-a[1]))
            intersections.sort()
            for left,right in zip(intersections[::2],intersections[1::2]):
                start=max(0,int(left+.5));end=min(1024,int(right+.5))
                pixels[(y*1024+start)*4:(y*1024+end)*4]=rgb*(end-start)
    catalog=ROOT/'build/AppIcons.xcassets';icon=catalog/'AppIcon.appiconset';icon.mkdir(parents=True,exist_ok=True)
    png(icon/'Icon.png',1024,1024,pixels)
    (catalog/'Contents.json').write_text(json.dumps({'info':{'version':1,'author':'xcode'}}))
    (icon/'Contents.json').write_text(json.dumps({'images':[{'filename':'Icon.png','idiom':'universal',
        'platform':'ios','size':'1024x1024'}],'info':{'version':1,'author':'xcode'}}))

def mesh(name):
    raw = (ASSETS / 'models' / (name + '.ply')).read_bytes()
    end = raw.index(b'end_header\n') + len(b'end_header\n')
    header = raw[:end].decode().splitlines()
    vertices, faces = [], []
    count_v = int(next(s.split()[-1] for s in header if s.startswith('element vertex ')))
    count_f = int(next(s.split()[-1] for s in header if s.startswith('element face ')))
    # Canonical files have float XYZ + uint ID, and uchar/uint face lists + uint ID.
    expected = ['property float x', 'property float y', 'property float z', 'property uint sentinel_vertex_id',
                'property list uchar uint vertex_indices', 'property uint sentinel_face_id']
    if [s for s in header if s.startswith('property ')] != expected:
        raise ValueError('Unsupported canonical PLY schema: ' + name)
    vertices = [None] * count_v
    faces = [None] * count_f
    for _ in range(count_v):
        x, y, z, index = struct.unpack_from('<fffI', raw, end); end += 16
        vertices[index] = [x, z, -y]
    for _ in range(count_f):
        n = raw[end]; end += 1
        loop = list(struct.unpack_from('<' + 'I' * n, raw, end)); end += 4 * n
        index, = struct.unpack_from('<I', raw, end); end += 4
        faces[index] = loop
    meta = json.loads((ASSETS / 'models' / (name + '.json')).read_text())
    assert len(meta['faces']) == len(faces) and all(vertices) and all(faces)
    return dict(vertices=vertices, faces=faces, pairs=[f['palette_pair'] for f in meta['faces']])

def mountains():
    paths = []
    def walk(node, fill=''):
        fill = node.get('fill', fill)
        if node.tag.endswith('path'):
            tokens = re.findall(r'[MmLlHhVvZz]|[-+]?(?:\d*\.\d+|\d+)', node.get('d'))
            points, x, y, start, command, i = [], 0, 0, (0, 0), '', 0
            while i < len(tokens):
                if tokens[i].isalpha():
                    command = tokens[i]; i += 1
                    if command.upper() == 'Z':
                        points.append(list(start)); x, y = start; continue
                c = command.upper(); relative = command.islower()
                a = float(tokens[i]); i += 1
                if c in ('M', 'L'):
                    b = float(tokens[i]); i += 1
                    x, y = (x+a, y+b) if relative else (a, b)
                    if c == 'M': start = (x, y); command = 'l' if relative else 'L'
                elif c == 'H': x = x+a if relative else a
                elif c == 'V': y = y+a if relative else a
                else: raise ValueError('Unsupported SVG command ' + command)
                points.append([x, y])
            paths.append(dict(fill=fill, points=points))
        for child in node: walk(child, fill)
    walk(ET.parse(ASSETS / 'images/title-mountains.svg').getroot())
    return paths

def project():
    objects = {}; counter = 0
    def add(kind, **properties):
        nonlocal counter
        counter += 1; key = f'{counter:024X}'
        objects[key] = dict(isa=kind, **properties); return key
    sources, references = [], []
    for file in sorted((ROOT / 'Sources').iterdir()):
        if file.suffix not in ('.m', '.h', '.metal'): continue
        type_ = {'.m': 'sourcecode.c.objc', '.h': 'sourcecode.c.h', '.metal': 'sourcecode.metal'}[file.suffix]
        ref = add('PBXFileReference', lastKnownFileType=type_, path='Sources/' + file.name, sourceTree='<group>')
        references.append(ref)
        if file.suffix != '.h': sources.append(add('PBXBuildFile', fileRef=ref))
    resource = add('PBXFileReference', lastKnownFileType='folder', path='build/GameAssets', sourceTree='<group>')
    references.append(resource)
    icon = add('PBXFileReference', lastKnownFileType='folder.assetcatalog', path='build/AppIcons.xcassets', sourceTree='<group>')
    references.append(icon)
    resources = add('PBXResourcesBuildPhase', buildActionMask=2147483647,
                    files=[add('PBXBuildFile', fileRef=resource),add('PBXBuildFile', fileRef=icon)], runOnlyForDeploymentPostprocessing=0)
    source_phase = add('PBXSourcesBuildPhase', buildActionMask=2147483647, files=sources,
                       runOnlyForDeploymentPostprocessing=0)
    frameworks = []
    for name in ('Foundation', 'UIKit', 'QuartzCore', 'Metal', 'MetalKit', 'CoreMotion', 'AVFoundation', 'JavaScriptCore'):
        ref = add('PBXFileReference', lastKnownFileType='wrapper.framework', name=name+'.framework',
                  path='System/Library/Frameworks/'+name+'.framework', sourceTree='SDKROOT')
        references.append(ref); frameworks.append(add('PBXBuildFile', fileRef=ref))
    framework_phase = add('PBXFrameworksBuildPhase', buildActionMask=2147483647, files=frameworks,
                          runOnlyForDeploymentPostprocessing=0)
    product = add('PBXFileReference', explicitFileType='wrapper.application', includeInIndex=0,
                  path='TheSentinel.app', sourceTree='BUILT_PRODUCTS_DIR')
    products = add('PBXGroup', children=[product], name='Products', sourceTree='<group>')
    group = add('PBXGroup', children=references+[products], sourceTree='<group>')
    def configs(target=False):
        refs = []
        for name in ('Debug', 'Release'):
            settings = dict(CLANG_ENABLE_OBJC_ARC='YES', CLANG_ENABLE_MODULES='YES',
                IPHONEOS_DEPLOYMENT_TARGET='15.0', SDKROOT='iphoneos', GCC_C_LANGUAGE_STANDARD='gnu17',
                GCC_PREPROCESSOR_DEFINITIONS=['$(inherited)', 'DEBUG=1'] if name=='Debug' else ['$(inherited)'],
                GCC_OPTIMIZATION_LEVEL='0' if name=='Debug' else 's')
            if target: settings.update(PRODUCT_BUNDLE_IDENTIFIER='org.ax1.sentinel', PRODUCT_NAME='TheSentinel',
                INFOPLIST_FILE='Info.plist', TARGETED_DEVICE_FAMILY='1,2', CODE_SIGN_STYLE='Automatic',
                ASSETCATALOG_COMPILER_APPICON_NAME='AppIcon',
                SUPPORTED_PLATFORMS='iphoneos iphonesimulator', ENABLE_USER_SCRIPT_SANDBOXING='YES')
            refs.append(add('XCBuildConfiguration', buildSettings=settings, name=name))
        return add('XCConfigurationList', buildConfigurations=refs, defaultConfigurationIsVisible=0,
                   defaultConfigurationName='Release')
    target = add('PBXNativeTarget', buildConfigurationList=configs(True),
        buildPhases=[source_phase,framework_phase,resources], buildRules=[], dependencies=[],
        name='TheSentinel', productName='TheSentinel', productReference=product,
        productType='com.apple.product-type.application')
    root = add('PBXProject', buildConfigurationList=configs(), compatibilityVersion='Xcode 14.0',
        developmentRegion='en', knownRegions=['en','Base'], mainGroup=group, productRefGroup=products,
        projectDirPath='', projectRoot='', targets=[target], attributes={'LastUpgradeCheck':'1600'})
    def encode(value, indent=0):
        pad='\t'*indent
        if isinstance(value,dict):
            return '{\n'+''.join(pad+'\t'+json.dumps(str(k))+' = '+encode(v,indent+1)+';\n' for k,v in value.items())+pad+'}'
        if isinstance(value,list): return '('+','.join(encode(v,indent) for v in value)+')'
        return str(value) if isinstance(value,int) else json.dumps(value)
    path=ROOT/'TheSentinel.xcodeproj'; path.mkdir(exist_ok=True)
    (path/'project.pbxproj').write_text('// !$*UTF8*$!\n'+encode(dict(archiveVersion=1,classes={},objectVersion=56,
        objects=objects,rootObject=root))+'\n')
    schemes=path/'xcshareddata/xcschemes'; schemes.mkdir(parents=True,exist_ok=True)
    scheme = ET.Element('Scheme', LastUpgradeVersion='1600', version='1.3')
    def reference(parent):
        return ET.SubElement(parent, 'BuildableReference', BuildableIdentifier='primary',
            BlueprintIdentifier=target, BuildableName='TheSentinel.app', BlueprintName='TheSentinel',
            ReferencedContainer='container:TheSentinel.xcodeproj')
    build = ET.SubElement(scheme, 'BuildAction', parallelizeBuildables='YES', buildImplicitDependencies='YES')
    actions = ET.SubElement(build, 'PreActions')
    action = ET.SubElement(actions, 'ExecutionAction',
        ActionType='Xcode.IDEStandardExecutionActionsCore.ExecutionActionType.ShellScriptAction')
    content = ET.SubElement(action, 'ActionContent', title='Prepare game assets',
        scriptText='set -eu\npython3 "$PROJECT_DIR/tools/prepare.py" --assets-only\n')
    reference(ET.SubElement(content, 'EnvironmentBuildable'))
    entry = ET.SubElement(ET.SubElement(build, 'BuildActionEntries'), 'BuildActionEntry',
        buildForTesting='YES', buildForRunning='YES', buildForProfiling='YES',
        buildForArchiving='YES', buildForAnalyzing='YES')
    reference(entry)
    launch = ET.SubElement(scheme, 'LaunchAction', buildConfiguration='Debug',
        selectedDebuggerIdentifier='Xcode.DebuggerFoundation.Debugger.LLDB',
        selectedLauncherIdentifier='Xcode.IDEFoundation.Launcher.LLDB', launchStyle='0',
        useCustomWorkingDirectory='NO', ignoresPersistentStateOnLaunch='NO', debugDocumentVersioning='YES',
        debugServiceExtension='internal', allowLocationSimulation='YES')
    reference(ET.SubElement(launch, 'BuildableProductRunnable', runnableDebuggingMode='0'))
    ET.SubElement(scheme, 'ArchiveAction', buildConfiguration='Release', revealArchiveInOrganizer='YES')
    ET.indent(scheme, space='  ')
    ET.ElementTree(scheme).write(schemes/'TheSentinel.xcscheme', encoding='utf-8', xml_declaration=True)


def prepare_assets():
    OUT.mkdir(parents=True,exist_ok=True)
    for name in ('world.js','game.js'): shutil.copy2(RULES/name,OUT/name)
    shutil.copy2(ROOT/'Sources/Bridge.js',OUT/'Bridge.js')
    for wav in AUDIO.glob('*.wav'): shutil.copy2(wav,OUT/wav.name)
    (OUT/'meshes.json').write_text(json.dumps([mesh(n) for n in NAMES],separators=(',',':')))
    (OUT/'mountains.json').write_text(json.dumps(mountains(),separators=(',',':')))
    energy_icons()
    app_icon()
    print('Prepared iOS game assets.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--assets-only', action='store_true',
        help='Prepare resources without rewriting the project or signing settings (used by Xcode).')
    args = parser.parse_args()
    prepare_assets()
    if not args.assets_only:
        project()
        print('Updated Xcode project and shared scheme.')
