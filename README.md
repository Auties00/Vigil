# Vigil

**A tiny, dependency-free, cross-platform network connectivity monitor for Java.**

## What is Vigil

Vigil tells you the moment your machine goes **online** or **offline**. It uses the operating system's own
**event-driven** notification APIs on Windows, Linux, macOS and the BSDs, so there is no busy polling and
changes are reported instantly, and falls back to lightweight interface polling everywhere else (Android,
iOS, ...).

"Online" means **operating-system-level reachability**, not a confirmed route to a particular host: the
native backends read the OS connectivity signal (a reachability flag or connectivity-level hint), and the
polling fallback looks for a non-loopback interface that is up and carries a usable address. Treat it as a
gate: *the network is plausibly usable* and let your own connection attempt be the source of truth. A
monitor reporting `ONLINE` while a server is unreachable just lets that one attempt fail

## Usage

```java
import com.github.auties00.vigil.ConnectivityMonitor;
import java.time.Duration;

// 1. Create (un-started). Register listeners BEFORE start() to receive the initial state.
var monitor = ConnectivityMonitor.create();                // default 5s polling fallback interval
// var monitor = ConnectivityMonitor.create(Duration.ofSeconds(2));  // custom fallback interval

// 2. Observe transitions. Listeners run on one dedicated dispatch thread, in order.
monitor.addListener(event -> System.out.printf(
        "%s -> %s%n", event.previous(), event.current()));

// 3. Start observing.
monitor.start();

// 4. Query or wait.
var online = monitor.isOnline();                           // current snapshot
monitor.awaitOnline();                                     // block until online
var up = monitor.awaitOnline(Duration.ofSeconds(10));      // bounded wait

// 5. Stop and release (idempotent; also closes via try-with-resources).
monitor.close();
```

## Install

Maven:

```xml
<dependency>
    <groupId>com.github.auties00</groupId>
    <artifactId>vigil</artifactId>
    <version>1.0.0</version>
</dependency>
```

Gradle:

```kotlin
implementation("com.github.auties00:vigil:1.0.0")
```

## Native access

The native backends issue restricted FFM calls. On Java 24+ this prints a warning unless native access is
granted. Grant it to the module (or the unnamed module on the classpath):

```sh
# modular
java --enable-native-access=com.github.auties00.vigil -m your.app/...

# classpath
java --enable-native-access=ALL-UNNAMED -cp ... YourApp
```

The polling fallback uses no native calls, so platforms that run on it need no flag.

## Platform support

| Platform                                      | Backend | Mechanism                                                    |
|-----------------------------------------------|---------|--------------------------------------------------------------|
| **Windows** (10 2004+)                        | native  | IP Helper: `NotifyAddrChange` + `GetNetworkConnectivityHint` |
| **Linux**                                     | native  | `NETLINK_ROUTE` socket + `getifaddrs`                        |
| **macOS**                                     | native  | `SCNetworkReachability` + `CFRunLoop`                        |
| **BSD** (FreeBSD, OpenBSD, NetBSD, DragonFly) | native  | `PF_ROUTE` routing socket + `getifaddrs`                     |
| other                                         | polling | `NetworkInterface`                                           |

`ConnectivityMonitor.create()` picks the best backend for the host automatically and degrades gracefully:
if a native backend can't initialise (missing system library, unresolved symbol, no FFM runtime) it falls
back to polling instead of failing. Call `isEventDriven()` to see which kind you got.

## License

[MIT](LICENSE) © Alessandro Autiero
