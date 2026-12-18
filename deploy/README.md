# Deploying to one server

This runs the whole app on a single Linux server: the website, the backend, PostgreSQL and
Redis. Caddy gets a free HTTPS certificate by itself. Only ports 80 and 443 are open to the
internet. The backend, database and Redis can only be reached from inside Docker.

You need two things that cost money and that only you can set up:

1. **A server.** Ubuntu 24.04 with **at least 2 GB of RAM** (Hetzner CX22, DigitalOcean, or similar,
   about $5 to $7 a month). The backend is compiled on the server, which needs the memory. If you
   pick 1 GB, add swap first or the build may run out of memory.
2. **A domain name** (about $10 to $15 a year). HTTPS needs one.

## Steps

1. **Point the domain at the server.** In your domain provider's DNS settings, add an `A` record
   for the name you want (for example `alerts.yourdomain.com`) with the server's IP address.
   Wait until it works: `ping alerts.yourdomain.com` should show your server's IP.

2. **Log in and lock it down.** Use an SSH key, not a password. Then allow only what is needed:
   ```
   ufw allow 22 && ufw allow 80 && ufw allow 443 && ufw enable
   ```
   Docker publishes ports by itself and goes around `ufw`, which is fine here because only
   `web` publishes ports (80 and 443). Never add a `ports:` line to the other services.

3. **Install Docker**, using the steps for Ubuntu at https://docs.docker.com/engine/install/ubuntu/

4. **Get the code and your settings.**
   ```
   git clone https://github.com/seannxh/crypto-alerts.git /opt/crypto-alerts
   cd /opt/crypto-alerts/deploy
   cp .env.example .env
   nano .env        # set DOMAIN, DB_PASSWORD and REDIS_PASSWORD
   ```

5. **Start it.** The first build takes several minutes.
   ```
   docker compose up -d --build
   ```
   Caddy asks for the certificate on the first visit. If it fails, `docker compose logs web` says
   why. The usual cause is DNS that has not reached the server yet.

6. **Check it.** Open `https://alerts.yourdomain.com`, create an account and an alert. Then
   `docker compose restart app` and check you are still logged in and the alert is still there.

7. **Turn on backups.** `./backup.sh` saves the database into `backups/` and keeps the newest 14.
   Add the cron line from the top of that file. Also copy the backups off the server now and then:
   a backup on the same disk does not help if the server is lost.

## Updating

```
cd /opt/crypto-alerts && git pull
cd deploy && docker compose up -d --build
```

Database changes are applied automatically when the app starts. The website image is rebuilt from
the `main` branch of `crypto-alerts-web`.

## Good to know

- **Secrets** live only in `deploy/.env` on the server. Never commit it.
- **Telegram** stays off until you set `TELEGRAM_BOT_TOKEN`.
- **One server is one point of failure.** If it goes down, so does the app. That is fine for a
  first version. Moving to several servers is a later step.
- This setup has not been run end to end yet. Expect to fix small things the first time, and
  tell me what the logs say.
