// Layer 2 for JavaScript: load every generated module and check that it exports a
// constructor under its file name. Run by `./gradlew :javascript:buildCheck`.

const fs = require('fs');
const path = require('path');

const generated = path.join(__dirname, 'generated');
const files = fs.existsSync(generated) ? fs.readdirSync(generated).filter((f) => f.endsWith('.js')).sort() : [];
if (files.length === 0) {
  console.error('no generated JavaScript files; run: ./gradlew :javascript:kscCompile');
  process.exit(1);
}
for (const f of files) {
  const mod = require(path.join(generated, f));
  const name = path.basename(f, '.js');
  if (typeof mod[name] !== 'function') throw new Error(f + ' does not export ' + name);
}
console.log('loaded', files.length, 'modules');
