/*
 * Aggregator header for jextract: surfaces the BSD routing-socket and libc
 * primitives BsdConnectivityMonitor uses.
 *
 * Event source: a PF_ROUTE/SOCK_RAW routing socket. The kernel delivers a
 * routing message on every link or address change, and a blocking read() per
 * change drives a re-evaluation; a routing socket needs no bind(). Current
 * state: getifaddrs(), online when a non-loopback interface is IFF_UP|IFF_RUNNING
 * with a non-loopback AF_INET/AF_INET6 address. Note the BSD struct sockaddr
 * leads with a one-byte sa_len, so sa_family is the byte at offset one.
 */
#include <sys/types.h>
#include <sys/socket.h>
#include <net/route.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <unistd.h>
