/* Browser-native readers: binary PLY, planar resources and indexed PNG atlases. */
window.Sentinel = window.Sentinel || {};
(function (S) {
    'use strict';
    const EGA = [0x000000, 0x0000aa, 0x00aa00, 0x00aaaa,
        0xaa0000, 0xaa00aa, 0xaa5500, 0xaaaaaa,
        0x555555, 0x5555ff, 0x55ff55, 0x55ffff,
        0xff5555, 0xff55ff, 0xffff55, 0xffffff];

    function bytes(base64) {
        return Uint8Array.from(atob(base64), c => c.charCodeAt(0));
    }

    function parsePLY(buffer) {
        const raw = buffer instanceof Uint8Array ? buffer : new Uint8Array(buffer);
        const marker = new TextEncoder().encode('end_header');
        let offset = -1;
        outer: for (let i = 0; i < Math.min(raw.length, 8192); ++i) {
            if (i && raw[i-1] !== 10) continue;
            for (let j = 0; j < marker.length; ++j) if (raw[i + j] !== marker[j]) continue outer;
            let end = i + marker.length;
            if (raw[end] === 13) ++end;
            if (raw[end] !== 10) continue;
            offset = end + 1;
            break;
        }
        if (offset < 0) throw new Error('PLY header is missing');
        const header = new TextDecoder().decode(raw.subarray(0, offset));
        if (!header.includes('format binary_little_endian 1.0')) throw new Error('Expected binary little-endian PLY');
        const view = new DataView(raw.buffer, raw.byteOffset, raw.byteLength);
        const types = {
            char: ['getInt8', 1], uchar: ['getUint8', 1], short: ['getInt16', 2],
            ushort: ['getUint16', 2], int: ['getInt32', 4], uint: ['getUint32', 4],
            float: ['getFloat32', 4], double: ['getFloat64', 8]
        };
        Object.assign(types, {int8: types.char, uint8: types.uchar, int16: types.short,
            uint16: types.ushort, int32: types.int, uint32: types.uint,
            float32: types.float, float64: types.double});
        const elements = [];
        for (const line of header.split('\n')) {
            const p = line.trim().split(/\s+/);
            if (p[0] === 'element') elements.push({name: p[1], count: Number(p[2]), props: []});
            if (p[0] === 'property') elements[elements.length - 1].props.push(p.slice(1));
        }
        function scalar(type) {
            if (!types[type]) throw new Error('Unsupported PLY type: ' + type);
            const [get, size] = types[type];
            const value = view[get](offset, true);
            offset += size;
            return value;
        }
        const vertices = [], faces = [];
        for (const element of elements) {
            for (let i = 0; i < element.count; ++i) {
                const record = {};
                for (const prop of element.props) {
                    if (prop[0] === 'list') {
                        const count = scalar(prop[1]);
                        if (count < 0 || count > 4096) throw new Error('Invalid PLY list');
                        record[prop[3]] = Array.from({length: count}, () => scalar(prop[2]));
                    } else record[prop[1]] = scalar(prop[0]);
                }
                if (element.name === 'vertex') vertices[record.sentinel_vertex_id ?? i] = [record.x, record.y, record.z];
                if (element.name === 'face') faces[record.sentinel_face_id ?? i] = record.vertex_indices;
            }
        }
        for (const face of faces) for (const index of face) {
            if (!vertices[index]) throw new Error('PLY face references a missing vertex');
        }
        return {vertices, faces};
    }

    const RESOURCE_WIDTH = 320, RESOURCE_HEIGHT = 200, RESOURCE_PLANE_COUNT = 4;
    const PLANE_WORD_BYTES = 2, PIXELS_PER_RESOURCE_GROUP = PLANE_WORD_BYTES * 8;
    const RESOURCE_GROUP_BYTES = RESOURCE_PLANE_COUNT * PLANE_WORD_BYTES;
    const RESOURCE_PIXEL_COUNT = RESOURCE_WIDTH * RESOURCE_HEIGHT;
    const RESOURCE_GROUP_COUNT = RESOURCE_PIXEL_COUNT / PIXELS_PER_RESOURCE_GROUP;
    const RESOURCE_BYTE_COUNT = RESOURCE_GROUP_COUNT * RESOURCE_GROUP_BYTES;

    function decodeResource(raw) {
        if (raw.length !== RESOURCE_BYTE_COUNT) throw new Error(`A Sentinel resource must contain ${RESOURCE_BYTE_COUNT} bytes`);
        const pixels = new Uint8Array(RESOURCE_PIXEL_COUNT);
        for (let group = 0; group < RESOURCE_GROUP_COUNT; ++group) {
            const at = group * RESOURCE_GROUP_BYTES;
            const plane0 = (raw[at] << 8) | raw[at + 1];
            const plane1 = (raw[at + PLANE_WORD_BYTES] << 8) | raw[at + PLANE_WORD_BYTES + 1];
            const plane2 = (raw[at + 2 * PLANE_WORD_BYTES] << 8) | raw[at + 2 * PLANE_WORD_BYTES + 1];
            const plane3 = (raw[at + 3 * PLANE_WORD_BYTES] << 8) | raw[at + 3 * PLANE_WORD_BYTES + 1];
            for (let pixel = 0; pixel < PIXELS_PER_RESOURCE_GROUP; ++pixel) {
                const shift = PIXELS_PER_RESOURCE_GROUP - 1 - pixel;
                pixels[group * PIXELS_PER_RESOURCE_GROUP + pixel] = ((plane0 >>> shift) & 1) |
                    (((plane1 >>> shift) & 1) << 1) | (((plane2 >>> shift) & 1) << 2) | (((plane3 >>> shift) & 1) << 3);
            }
        }
        return pixels;
    }

    function readPNG(base64) {
        return new Promise((resolve, reject) => {
            const image = new Image();
            image.onload = () => {
                try {
                    const canvas = document.createElement('canvas');
                    canvas.width = image.width; canvas.height = image.height;
                    const context = canvas.getContext('2d', {willReadFrequently: true});
                    context.drawImage(image, 0, 0);
                    resolve({width: image.width, height: image.height,
                        data: context.getImageData(0, 0, image.width, image.height).data});
                } catch (error) { reject(error); }
            };
            image.onerror = () => reject(new Error('Unable to decode embedded PNG'));
            image.src = 'data:image/png;base64,' + base64;
        });
    }

    function readSVG(base64) {
        return new Promise((resolve, reject) => {
            const image = new Image();
            image.onload = () => resolve(image);
            image.onerror = () => reject(new Error('Unable to decode title mountain SVG'));
            image.src = 'data:image/svg+xml;base64,' + base64;
        });
    }

    async function loadAssets(files = S.assetFiles, forEditing = false) {
        const json = name => JSON.parse(new TextDecoder().decode(bytes(files[name])));
        const manifest = json('models/models.json');
        // IDs 0..6 are playable objects; 7..9 are original block-letter meshes.
        // Editors still validate the complete manifest, including unused artwork.
        const modelFiles = forEditing ? manifest.models : manifest.models.slice(0,7);
        const models = modelFiles.map(name => {
            const metadata = json('models/' + name);
            const mesh = parsePLY(bytes(files['models/' + metadata.mesh]));
            if (!metadata.faces || metadata.faces.length !== mesh.faces.length) throw new Error(name + ': face metadata count differs from PLY');
            for (const face of metadata.faces) if (!face.palette_pair || face.palette_pair.some(n => !Number.isInteger(n) || n < 0 || n > 15)) throw new Error(name + ': invalid face palette');
            return {...metadata, materials: metadata.faces, ...mesh};
        });
        const fontLayout = json('images/font.json'), iconLayout = json('images/icons.json');
        const {first_character: first, glyph_count: count, columns, glyph_width: glyphWidth, glyph_height: glyphHeight} = fontLayout;
        if (![count,columns,glyphWidth,glyphHeight].every(n => Number.isInteger(n) && n > 0) ||
            !Number.isInteger(first) || first < 0 || first > 63 || first + count <= 63 || first + count > 65536)
            throw new Error('Font layout must contain positive dimensions and the ? fallback');
        if (![iconLayout.tile_width,iconLayout.tile_height].every(n => Number.isInteger(n) && n > 0) ||
            !Array.isArray(iconLayout.tiles) || !iconLayout.tiles.length) throw new Error('Invalid icon tile layout');
        const names = iconLayout.tiles.map(tile => tile.name);
        if (names.some(name => typeof name !== 'string' || !name) || new Set(names).size !== names.length ||
            ['robot','tree_left','tree_right','boulder_left','boulder_right','golden_robot'].some(name => !names.includes(name)))
            throw new Error('Icon layout requires unique names and every energy icon');
        const banks = iconLayout.banks;
        const packedBank = Array.isArray(banks) && banks.find(bank => bank.layout === 'packed');
        if (!packedBank) throw new Error('Icon layout requires a packed color bank');
        const readBank = async bank => {
            if (!Array.isArray(bank.palette) || bank.palette.length !== (bank.layout === 'cga' ? 4 : 16) ||
                bank.palette.some(rgb => !Array.isArray(rgb) || rgb.length !== 3 || rgb.some(c => !Number.isInteger(c) || c < 0 || c > 255)))
                throw new Error('Invalid icon bank palette');
            const image = await readPNG(files['images/' + bank.file]);
            if (image.width !== iconLayout.tiles.length * iconLayout.tile_width || image.height !== iconLayout.tile_height)
                throw new Error('Icon image dimensions differ from its tile layout');
            return {...image, layout: iconLayout, palette: bank.palette.map(([r,g,b]) => (r << 16) | (g << 8) | b)};
        };
        const [fontImage, icons, mountains] = await Promise.all([readPNG(files['images/' + fontLayout.file]),
            readBank(packedBank), readSVG(files['images/title-mountains.svg'])]);
        if (fontImage.width !== columns * glyphWidth || fontImage.height !== Math.ceil(count / columns) * glyphHeight)
            throw new Error('Font image dimensions differ from its glyph layout');
        const font = {...fontImage, layout: fontLayout};
        if (forEditing) await Promise.all(banks.filter(bank => bank !== packedBank).map(readBank));
        const resources = {};
        const resourceNames = forEditing ? ['Sentry','Skybox','Tfinal'] : ['Skybox','Tfinal'];
        for (const name of resourceNames) resources[name] = decodeResource(bytes(files['original/' + name + '.bin']));
        return {models, font, icons, mountains, resources, palette: EGA};
    }
    S.Assets = {bytes, parsePLY, decodeResource, readPNG,
        load: files => loadAssets(files), validate: files => loadAssets(files,true), palette: EGA};
}(window.Sentinel));
