# Splunk + Spring Boot (Local Setup, No SSL)

Send Spring Boot logs to Splunk using the HTTP Event Collector (HEC) with Log4j2. Local dev only: SSL is disabled, so no certificates are needed.

## 1. Run Splunk in Docker

`docker-compose.yml`

```yaml
services:
  splunk:
    image: splunk/splunk:latest
    container_name: splunk-new
    hostname: splunk-new
    ports:
      - "8000:8000"   # Splunk Web UI
      - "8088:8088"   # HTTP Event Collector (HEC)
      - "8089:8089"   # Management port
    environment:
      SPLUNK_GENERAL_TERMS: "--accept-sgt-current-at-splunk-com"
      SPLUNK_START_ARGS: "--accept-license"
      SPLUNK_PASSWORD: "<choose-a-password>"
    volumes:
      - splunk-var:/opt/splunk/var
      - splunk-etc:/opt/splunk/etc
    restart: unless-stopped

volumes:
  splunk-var:
  splunk-etc:
```

Start it and open http://localhost:8000 (user `admin`, password from the compose file):

```bash
docker compose up -d
```

## 2. Configure HEC (no SSL)

1. **Settings → Data Inputs → HTTP Event Collector → Global Settings**
    - All Tokens: **Enabled**
    - Enable SSL: **untick**
    - HTTP Port Number: `8088`
    - Save
2. **New Token** (name e.g. `springboot-hec`)
    - Select the `main` index as the allowed and default index
    - Finish and copy the token value
3. Restart the container if HEC doesn't respond: `docker restart splunk-new`

### Verify HEC works

PowerShell:
```powershell
Invoke-RestMethod -Uri "http://localhost:8088/services/collector/event" `
  -Method Post `
  -Headers @{ Authorization = "Splunk <your-token>" } `
  -Body '{"event":"hello from test","index":"main"}'
```

Linux / macOS / Git Bash:
```bash
curl http://localhost:8088/services/collector/event \
  -H "Authorization: Splunk <your-token>" \
  -d '{"event":"hello from test","index":"main"}'
```

Expected: `{"text":"Success","code":0}`. Then search `index="main" hello` in Splunk.

> In PowerShell, `curl` is an alias for `Invoke-WebRequest`. Use `curl.exe` or `Invoke-RestMethod`.

## 3. Spring Boot integration

### `pom.xml`

Use Log4j2 instead of the default Logback, and add the Splunk library (it is not on Maven Central).

```xml
<repositories>
  <repository>
    <id>splunk-artifactory</id>
    <url>https://splunk.jfrog.io/splunk/ext-releases-local</url>
  </repository>
</repositories>

<dependencies>
  <dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter</artifactId>
    <exclusions>
      <exclusion>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-logging</artifactId>
      </exclusion>
    </exclusions>
  </dependency>

  <dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-log4j2</artifactId>
  </dependency>

  <dependency>
    <groupId>com.splunk.logging</groupId>
    <artifactId>splunk-library-javalogging</artifactId>
    <version>1.11.8</version>
  </dependency>
</dependencies>
```

If other starters (e.g. `spring-boot-starter-web`) pull Logback back in, exclude `spring-boot-starter-logging` there as well.

### `src/main/resources/log4j2-spring.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<Configuration status="WARN" packages="com.splunk.logging">

    <Appenders>
        <!-- Application console -->
        <Console name="Console" target="SYSTEM_OUT">
            <PatternLayout pattern="%d{ISO8601} %-5level [%t] %c - %msg%n%throwable"/>
        </Console>

        <!-- Splunk HEC (plain HTTP, no SSL) -->
        <SplunkHttp
                name="SplunkHttp"
                url="http://localhost:8088"
                token="${env:token}"
                host="localhost"
                index="main"
                type="event"
                source="spring_boot"
                sourcetype="log4j"
                messageFormat="text"
                batch_size_count="1">
            <PatternLayout pattern="%d{ISO8601} %-5level [%t] %c - %m"/>
        </SplunkHttp>
    </Appenders>

    <Loggers>
        <Root level="INFO">
            <AppenderRef ref="Console"/>
            <AppenderRef ref="SplunkHttp"/>
        </Root>
    </Loggers>

</Configuration>
```

Notes:
- `url` must be `http://` because SSL is off in HEC.
- The pattern includes timestamp, level and logger so you can search by level in Splunk.
- `batch_size_count="1"` sends each log immediately. Good for local testing; raise it for real workloads.
- If the app itself runs in Docker, replace `localhost` with `splunk-new` (same compose network) or `host.docker.internal`.

### Provide the token as an environment variable

The variable must be visible to the process running the app.

- **IntelliJ:** Run Configuration → Environment variables → `token=<your-token>`
- **PowerShell:** `$env:token="<your-token>"` then `mvn spring-boot:run`
- **Linux / macOS:** `export token=<your-token>`

Never commit the real token to Git.

### Run and verify

Start the app, hit an endpoint that logs something, then search in Splunk:

```
index="main" source="spring_boot"
```

## 4. Troubleshooting

| Problem | Fix |
|---|---|
| No logs in Splunk, no errors in app | Set `status="DEBUG"` on `<Configuration>` and read the first lines of startup output |
| 403 / invalid token | Token wrong or disabled. Check that `${env:token}` resolves (hardcode it temporarily to test) |
| Connection refused / reset | Container not running, SSL still enabled, or HEC disabled in Global Settings |
| Appender silently skipped | `splunk-library-javalogging` missing or the Splunk repository not added in `pom.xml` |
| Test event works but app logs don't | Env variable not set in the app's run configuration |
| Search shows nothing | Widen the time range and check `index=* source="spring_boot"` |

## 5. Querying in Splunk (Search & Reporting)

Open **Apps → Search & Reporting**, pick a **time range** at the right of the search bar, then type a search in SPL (Search Processing Language).

### 5.1 Basic searches

```spl
index="main"
index="main" source="spring_boot"
index="main" sourcetype="log4j"
index="main" host="localhost"
```

### 5.2 Keyword and text search

```spl
index="main" "OrderService:addOrder"            # exact phrase
index="main" ERROR                               # keyword (case-insensitive)
index="main" order*                              # wildcard
index="main" ERROR OR WARN                       # boolean
index="main" "OrderService" NOT "response"       # exclude
index="main" (ERROR OR WARN) "OrderController"   # grouping
```

### 5.3 Time filters

Use the time picker, or put the range in the query:

```spl
index="main" earliest=-15m
index="main" earliest=-1h latest=-5m
index="main" earliest="12/14/2026:10:00:00" latest="12/14/2026:12:00:00"
```

### 5.4 Pick and shape fields

```spl
index="main" | table _time host source _raw
index="main" | head 20                  # first 20 events
index="main" | tail 20
index="main" | sort - _time             # newest first
index="main" | dedup _raw               # remove duplicates
```

### 5.5 Extract fields from log text

Your log lines are plain text, so extract fields with `rex`:

```spl
index="main" source="spring_boot"
| rex "(?<level>INFO|WARN|ERROR|DEBUG)\s+\[(?<thread>[^\]]+)\]\s+(?<logger>\S+)"
| table _time level thread logger
```

Extract a value from the JSON inside the message:

```spl
index="main" "addOrder response"
| rex "\"transactionId\":\"(?<transactionId>[^\"]+)\""
| table _time transactionId
```

Or let Splunk parse the JSON part:

```spl
index="main" "addOrder response"
| rex "response\s+(?<json>\{.*\})"
| spath input=json
| table id name qty price transactionId
```

### 5.6 Aggregate and report

```spl
index="main" | stats count by source
index="main" | rex "(?<level>INFO|WARN|ERROR)\s" | stats count by level
index="main" | timechart span=1m count                     # logs per minute
index="main" | rex "(?<level>INFO|WARN|ERROR)\s" | timechart span=5m count by level
index="main" | top limit=5 host
```

Results appear in the **Statistics** and **Visualization** tabs (bar, line, pie, etc.).

### 5.7 Other ways to explore without writing SPL

- **Fields sidebar:** click a field (`host`, `source`, `sourcetype`) to see top values; click a value to add it to the search.
- **Click inside an event:** select a word and choose *Add to search* or *Exclude from search*.
- **Timeline bar:** drag over a bar to zoom into a time window.
- **Patterns tab:** groups similar log lines automatically.
- **Save As → Alert / Report / Dashboard Panel:** schedule a search, get notified on errors, or build dashboards.
- **Settings → Searches, reports, and alerts:** manage saved searches.

### 5.8 Useful tips

- Time range matters: "Last 24 hours" hides older events.
- Narrow with `index=` and `source=` first. It makes searches much faster.
- Use `| search level=ERROR` after `rex` to filter on extracted fields.
- Search mode: **Smart** (default), **Fast** (quick, fewer fields), **Verbose** (all fields).