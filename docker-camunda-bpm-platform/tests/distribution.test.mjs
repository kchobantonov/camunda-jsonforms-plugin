import assert from 'node:assert/strict';
import { test } from 'node:test';
import { mkdtempSync, mkdirSync, readFileSync, writeFileSync, rmSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';

// Exercise the download/extraction flow without network or writes to system paths.
function download(overrides = {}, secret = false) {
  const root = mkdtempSync(join(tmpdir(), 'distribution-test-'));
  const scratch = join(root, 'scratch');
  const runtime = join(root, 'runtime');
  const repository = join(root, 'repository');
  const bin = join(root, 'bin');
  try {
    for (const dir of [scratch, repository, bin]) mkdirSync(dir);
    writeFileSync(join(scratch, 'camunda-tomcat.sh'), 'startup');
    writeFileSync(join(scratch, 'settings.xml'), '<settings/>');
    if (secret) writeFileSync(join(scratch, 'maven-settings.xml'), '<settings/>');
    const stub = `#!/usr/bin/env node
const fs = require('node:fs'), path = require('node:path');
const command = path.basename(process.argv[1]), args = process.argv.slice(2);
fs.appendFileSync(process.env.TRACE, JSON.stringify({command,args})+'\\n');
const prop = name => args.find(arg => arg.startsWith('-D'+name+'='))?.split('=').slice(1).join('=');
const touch = file => { fs.mkdirSync(path.dirname(file),{recursive:true}); fs.writeFileSync(file,'fixture'); };
if (command==='wget') { if(process.env.FAIL_DOWNLOAD==='true') process.exit(1); touch(args[args.indexOf('-O')+1]); }
if (command==='tar') { const dir=args[args.indexOf('-C')+1]; fs.mkdirSync(path.join(dir,'lib'),{recursive:true}); fs.mkdirSync(path.join(dir,'bin')); }
if (command==='xmlstarlet') process.stdout.write(args.includes('//_:version.mysql')?'8.3.0':'42.5.5');
if (command==='mvn') {
 if (args.includes('dependency:get')) touch(path.join(prop('maven.repo.local'),prop('artifactId')+'-'+prop('version')+'.'+prop('packaging')));
 else { const [group,name,version,type] = prop('artifact').split(':'); touch(path.join(prop('outputDirectory'),name+'-'+version+'.'+type)); }
}
`;
    for (const name of ['mvn', 'wget', 'tar', 'xmlstarlet'])
      writeFileSync(join(bin, name), stub, { mode: 0o755 });
    const script = readFileSync(new URL('../download.sh', import.meta.url), 'utf8').replace(
      /\/m2-repository|\/tmp\/|\/camunda(?=\/|\s|;|$)/g,
      (match) =>
        match === '/m2-repository' ? repository : match === '/tmp/' ? scratch + '/' : runtime,
    );
    const file = join(root, 'download.sh');
    writeFileSync(file, script);
    const result = spawnSync('sh', ['-e', file], {
      encoding: 'utf8',
      env: {
        PATH: bin + ':' + process.env.PATH,
        TRACE: join(root, 'trace'),
        VERSION: '7.24.0',
        DISTRO: 'tomcat',
        SNAPSHOT: 'false',
        EE: 'false',
        JMX_PROMETHEUS_VERSION: '1.0.1',
        ...overrides,
      },
    });
    const calls = existsSync(join(root, 'trace'))
      ? readFileSync(join(root, 'trace'), 'utf8').trim().split('\n').map(JSON.parse)
      : [];
    return {
      status: result.status,
      output: result.stdout + result.stderr,
      calls,
      startup: result.status === 0 ? readFileSync(join(runtime, 'camunda.sh'), 'utf8') : null,
    };
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

test('release uses the public archive and Maven Central metadata, then installs the launcher', () => {
  const result = download();
  assert.equal(result.status, 0, result.output);
  assert.equal(result.startup, 'startup');
  assert(
    result.calls.some(
      (c) =>
        c.command === 'wget' &&
        c.args.includes(
          'https://downloads.camunda.cloud/release/camunda-bpm/tomcat/7.24/camunda-bpm-tomcat-7.24.0.tar.gz',
        ),
    ),
  );
  assert(!result.calls.some((c) => c.args.includes('-DartifactId=camunda-bpm-tomcat')));
  assert(
    result.calls.some((c) =>
      c.args.includes('-DremoteRepositories=camunda-nexus::::https://repo.maven.apache.org/maven2'),
    ),
  );
  assert(
    result.calls.some((c) => c.args.includes('-Dartifact=com.mysql:mysql-connector-j:8.3.0:jar')),
  );
  assert(
    result.calls.some((c) =>
      c.args.includes('-Dartifact=io.prometheus.jmx:jmx_prometheus_javaagent:1.0.1:jar'),
    ),
  );
});

test('snapshot uses Maven snapshot coordinates and optional secret settings', () => {
  const result = download({ SNAPSHOT: 'true', JMX_PROMETHEUS_VERSION: '1.0.1' }, true);
  assert.equal(result.status, 0, result.output);
  assert(!result.calls.some((c) => c.command === 'wget'));
  assert(
    result.calls.some(
      (c) =>
        c.args.includes('-DartifactId=camunda-bpm-tomcat') &&
        c.args.includes('-Dversion=7.24.0-SNAPSHOT'),
    ),
  );
  assert(result.calls.some((c) => c.args.some((a) => a.endsWith('/maven-settings.xml'))));
  assert(
    result.calls.some((c) =>
      c.args.includes('-Dartifact=io.prometheus.jmx:jmx_prometheus_javaagent:1.0.1:jar'),
    ),
  );
});

test('explicit archive and driver versions override discovery', () => {
  const result = download({
    CAMUNDA_DISTRO_URL: 'https://example.test/runtime.tar.gz',
    MYSQL_VERSION: '8.4.0',
    POSTGRESQL_VERSION: '42.7.0',
  });
  assert.equal(result.status, 0, result.output);
  assert(
    result.calls.some(
      (c) => c.command === 'wget' && c.args.includes('https://example.test/runtime.tar.gz'),
    ),
  );
  assert(!result.calls.some((c) => c.command === 'xmlstarlet'));
  assert(
    result.calls.some((c) => c.args.includes('-Dartifact=org.postgresql:postgresql:42.7.0:jar')),
  );
});

test('an incomplete proxy setting fails before attempting a download', () => {
  const result = download({ MAVEN_PROXY_HOST: 'proxy.example.test' });
  assert.notEqual(result.status, 0);
  assert.match(result.output, /MAVEN_PROXY_PORT must be set/);
});

test('a failed archive download stops before extraction or dependency installation', () => {
  const result = download({ FAIL_DOWNLOAD: 'true' });
  assert.notEqual(result.status, 0);
  assert(result.calls.some((c) => c.command === 'wget'));
  assert(!result.calls.some((c) => c.command === 'tar' || c.command === 'mvn'));
});
