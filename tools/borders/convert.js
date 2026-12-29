// 국경 자료를 앱에 넣을 작은 파일로 바꾼다. 앱 빌드 때는 돌지 않는다. 자료를 새로 받을 때만 쓴다.
//
//   npm pack @rapideditor/country-coder@6.0.0   (ISC License)
//   tar xzf rapideditor-country-coder-6.0.0.tgz
//   node tools/borders/convert.js package/src/data/borders.json \
//        core/src/main/resources/com/devkorea1m/weatherwake/geo/borders.bin
//
// 형식 (수는 모두 varint, 좌표는 1e-5 도 단위 zigzag 차분):
//   영역 수, { 코드 2글자, 소속 나라 2글자, 고리 수, { 점 수, { 경도, 위도 } } }
// 섬과 구멍은 구분하지 않는다. 짝수-홀수 규칙으로 안팎을 가리면 구멍이 저절로 빠진다.
const fs = require('fs');
const [, , src, dst] = process.argv;
const out = [];
const varint = n => { while (n > 127) { out.push((n % 128) | 128); n = Math.floor(n / 128); } out.push(n); };
const zigzag = n => varint(n < 0 ? -2 * n - 1 : 2 * n);
const code = s => { if (!/^[A-Z]{2}$/.test(s)) throw new Error('코드 오류 ' + s); out.push(s.charCodeAt(0), s.charCodeAt(1)); };

const features = JSON.parse(fs.readFileSync(src)).features
    .filter(f => f.geometry && (f.properties.iso1A2 || f.properties.country));
varint(features.length);
for (const { properties: p, geometry } of features) {
    const rings = geometry.coordinates.flat();
    code(p.iso1A2 || p.country);
    code(p.country || p.iso1A2);
    varint(rings.length);
    for (const ring of rings) {
        varint(ring.length);
        let x = 0, y = 0;
        for (const [lon, lat] of ring) {
            const nx = Math.round(lon * 1e5), ny = Math.round(lat * 1e5);
            zigzag(nx - x); zigzag(ny - y);
            x = nx; y = ny;
        }
    }
}
fs.writeFileSync(dst, Buffer.from(out));
console.log(features.length + '개 영역, ' + out.length + '바이트');
