// Regenerates src/app/api/schema.d.ts from the running backend's OpenAPI document.
// Usage: start the backend (cd backend && ./mvnw spring-boot:run), then npm run api.
import { execFileSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';

const url = process.env.API_DOCS ?? 'http://localhost:8080/v3/api-docs';
const response = await fetch(url);
if (!response.ok) throw new Error(`${url} answered ${response.status}`);
writeFileSync('openapi.json', JSON.stringify(await response.json(), null, 2) + '\n');
execFileSync('npx', ['-y', 'openapi-typescript@7', 'openapi.json', '-o', 'src/app/api/schema.d.ts'], { stdio: 'inherit' });
