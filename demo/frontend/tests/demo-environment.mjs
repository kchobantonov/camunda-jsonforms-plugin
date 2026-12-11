import { mkdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

/** Shared connection and screenshot settings for live demo browser checks. */
export function demoEnvironment() {
  const base = (process.env.CAMUNDA_DEMO_URL ?? 'http://localhost:8080').replace(/\/$/, '');
  const username = process.env.CAMUNDA_DEMO_USER ?? 'demo';
  const password = process.env.CAMUNDA_DEMO_PASSWORD ?? 'demo';
  const headers = {
    Authorization: 'Basic ' + Buffer.from(username + ':' + password).toString('base64'),
  };
  const artifacts = fileURLToPath(new URL('../../target/browser-smoke/', import.meta.url));
  mkdirSync(artifacts, { recursive: true });
  return { base, username, password, headers, artifacts };
}
