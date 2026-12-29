# Backrooms VHS — Backend en Cloudflare (Workers + D1 + Durable Objects)

Este backend es agnóstico a los niveles: agregar un nivel nuevo en el futuro solo requiere actualizar `LEVEL_MIN_VERSION` en `worker.ts`, sin migrar la base de datos D1.

## Pasos para desplegar

1. Crea la base de datos D1:
   ```bash
   npx wrangler d1 create backrooms-vhs-db
   ```
   Copia el `database_id` generado en `wrangler.toml`.

2. Aplica el esquema inicial:
   ```bash
   npx wrangler d1 execute backrooms-vhs-db --file=./schema.sql
   ```

3. Configura los secretos en Cloudflare (nunca en el código):
   ```bash
   npx wrangler secret put JWT_SECRET
   npx wrangler secret put GOOGLE_WEB_CLIENT_ID
   ```

4. Despliega el Worker:
   ```bash
   npx wrangler deploy
   ```

5. En el panel **Secrets** de AI Studio (`.env`), configura:
   - `CLOUDFLARE_WORKER_URL=https://tu-worker.workers.dev`
   - `GOOGLE_WEB_CLIENT_ID=tu-client-id.apps.googleusercontent.com`
