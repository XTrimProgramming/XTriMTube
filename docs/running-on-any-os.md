# Running this on Linux, macOS or Windows

Every command in this repository is written for **bash** — the shell on Linux and macOS, and
available on Windows through Git Bash (it ships with Git) or WSL. That is the default because
it is what most developers and most documentation use.

The episodes are filmed on a Windows machine, so a few commands appear in PowerShell form on
screen. **Only a handful of commands actually differ.** This page is the complete list; if a
command is not here, it is identical on all three systems.

## What is already the same everywhere

`docker`, `docker compose`, `docker exec`, `mvn`, `psql`, `git`, and plain `curl` calls all
take the same arguments on every platform. Most of what the series types is in this group.

## The six that differ

### 1. Setting an environment variable for one command

Used constantly, to run against Postgres instead of in-process H2.

```bash
# bash — Linux, macOS, Git Bash, WSL
SPRING_PROFILES_ACTIVE=docker mvn spring-boot:run
```

```powershell
# PowerShell — no inline prefix exists, so set it first
$env:SPRING_PROFILES_ACTIVE='docker'; mvn spring-boot:run
```

### 2. Capturing a token from a JSON response

```bash
# bash — no jq required
TOKEN=$(curl -s -X POST http://localhost:8081/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"creator@xtrimtube.dev","password":"supersecret1"}' \
  | grep -o '"accessToken" : "[^"]*"' | cut -d'"' -f4)
```

```powershell
# PowerShell — note Invoke-RestMethod, NOT curl.exe (see the warning below)
$body = '{"email":"creator@xtrimtube.dev","password":"supersecret1"}'
$t = (Invoke-RestMethod -Method Post -Uri http://localhost:8081/api/auth/login `
      -ContentType application/json -Body $body).accessToken
```

> **The Windows trap worth knowing.** `curl.exe` cannot reliably carry a JSON body from
> PowerShell — the quoting does not survive the hand-off and the request arrives malformed,
> usually as a `400`. Use `Invoke-RestMethod` for anything with a JSON body. In bash, `curl`
> works exactly as written.

### 3. Sending a JSON body

```bash
curl -X POST http://localhost:8080/api/videos \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"title":"Stateless auth","durationSeconds":720}'
```

```powershell
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/videos `
  -ContentType application/json -Headers @{Authorization="Bearer $t"} `
  -Body '{"title":"Stateless auth","durationSeconds":720}'
```

### 4. Decoding a JWT payload (episode 7)

```bash
# bash — the payload is the middle of the three dot-separated sections
echo "$TOKEN" | cut -d. -f2 | tr '_-' '/+' | base64 -d
```

```powershell
$p = $t.Split('.')[1]; $p += '=' * ((4 - $p.Length % 4) % 4)
[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($p.Replace('-','+').Replace('_','/')))
```

### 5. Stopping a service that is holding a port

The portable answer is the best one: **press `Ctrl+C` in the terminal running it.** That
behaves identically everywhere and is what you would actually do. If you need to kill it from
another terminal:

```bash
# Linux / macOS
kill $(lsof -t -i:8081)
```

```powershell
# Windows
Stop-Process -Id (Get-NetTCPConnection -LocalPort 8081 -State Listen |
  Select-Object -First 1 -ExpandProperty OwningProcess) -Force
```

### 6. Making a large test file (episode 11)

Episode 11 uploads a 500MB file, and you need one to upload.

```bash
# Linux / macOS / Git Bash — random bytes, so nothing compresses it away
head -c 500000000 /dev/urandom > /tmp/big.bin
```

```powershell
# Windows — instant, because the file is allocated rather than written
fsutil file createnew "$env:TEMP\big.bin" 500000000
```

The PowerShell version produces a **sparse** file of zeros. That is fine for testing the
upload — 500,000,000 bytes still cross the wire — but it compresses to nothing, so do not
use it to measure throughput anywhere real.

Python works everywhere and is already installed for media-service:

```bash
python -c "open('/tmp/big.bin','wb').write(bytes(500_000_000))"
```

## One thing that is not a shell difference

`$TOKEN` in bash and `$t` in PowerShell are just variable names, and `$env:X` versus `X=…` is
just syntax. But `curl` on Windows is genuinely a **different program** — PowerShell aliases
`curl` to `Invoke-WebRequest`, which does not take `-X`, `-H` or `-d`. That is why every
Windows example here says `curl.exe` explicitly when it means the real curl, or avoids it
entirely in favour of `Invoke-RestMethod`.

## Java and Maven

Both are identical across platforms; only the install differs. The series uses **JDK 17** and
Maven 3.9. If `mvn -v` reports a different JDK than you expect, `JAVA_HOME` is pointing
somewhere else — a common state on machines with several JDKs installed.
