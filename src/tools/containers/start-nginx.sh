#!/bin/sh
set -eu

awk '
    $1 == "nameserver" {
        address = $2
        if (address ~ /:/) address = "[" address "]"
        resolvers = resolvers " " address
    }
    END {
        if (resolvers == "") exit 1
        print "resolver" resolvers " valid=10s ipv6=off;"
    }
' /etc/resolv.conf > /tmp/resolver.conf

exec nginx -g 'daemon off;'
