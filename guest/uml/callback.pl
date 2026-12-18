#!/usr/bin/perl
use strict;
use warnings;
use IO::Socket::INET;
alarm 9;
my $line = <STDIN> // exit 1;
exit 1 unless $line =~ m{\A(localhost|127\.0\.0\.1) ([0-9]{4,5}) (/[!-~]{0,16383})\n\z};
my ($host, $port, $path) = ($1, $2, $3);
exit 1 if $port < 1024 || $port > 65535;
my $conn = IO::Socket::INET->new(PeerAddr => "127.0.0.1", PeerPort => $port, Proto => "tcp", Timeout => 4) or exit 1;
print $conn "GET $path HTTP/1.1\r\nHost: $host:$port\r\nConnection: close\r\n\r\n" or exit 1;
my $response = <$conn> // exit 1;
exit($response =~ m{\AHTTP/1\.[01] [23][0-9]{2} } ? 0 : 1);
