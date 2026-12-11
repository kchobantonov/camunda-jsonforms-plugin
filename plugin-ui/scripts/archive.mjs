import { execFileSync } from 'node:child_process';
import { readdirSync, writeFileSync } from 'node:fs';
import { dirname, basename, join } from 'node:path';
import { gzipSync } from 'node:zlib';

/** Stable package archives: identical source inputs must satisfy a frozen lockfile. */
export function packDirectory(directory, destination) {
  const parent = dirname(directory);
  const entries = [];
  function visit(relative) {
    entries.push(relative);
    for (const entry of readdirSync(join(parent, relative), { withFileTypes: true }).sort((a, b) =>
      a.name.localeCompare(b.name, 'en'),
    )) {
      const name = relative + '/' + entry.name;
      if (entry.isDirectory()) visit(name);
      else entries.push(name);
    }
  }
  visit(basename(directory));
  const archive = execFileSync(
    'tar',
    [
      '--format=ustar',
      '--no-xattrs',
      '--no-acls',
      '--no-recursion',
      '-cf',
      '-',
      '-C',
      parent,
      '-T',
      '-',
    ],
    { input: entries.join('\n') + '\n', maxBuffer: 256 * 1024 * 1024 },
  );
  for (let offset = 0; offset + 512 <= archive.length;) {
    const header = archive.subarray(offset, offset + 512);
    if (header.every((byte) => byte === 0)) break;
    const size = parseInt(header.toString('ascii', 124, 136).replace(/\0.*$/, '').trim(), 8) || 0;
    header.write(header[156] === 53 ? '0000755\0' : '0000644\0', 100, 'ascii');
    header.write('0000000\0', 108, 'ascii');
    header.write('0000000\0', 116, 'ascii');
    header.write('00000000000\0', 136, 'ascii');
    header.fill(0, 265, 329);
    header.fill(32, 148, 156);
    const checksum = header.reduce((sum, byte) => sum + byte, 0);
    header.write(checksum.toString(8).padStart(6, '0') + '\0 ', 148, 'ascii');
    offset += 512 + Math.ceil(size / 512) * 512;
  }
  writeFileSync(destination, gzipSync(archive, { level: 9 }));
}
