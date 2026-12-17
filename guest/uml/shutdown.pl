#!/usr/bin/perl
# SPDX-License-Identifier: MIT
use strict;
use warnings;
use POSIX qw(WNOHANG);
use Time::HiRes qw(sleep);

die "requires UML init" unless $$ == 1 && -b "/dev/ubda";
$| = 1;
chdir "/" or die $!;
sub userspace {
    my ($path) = @_;
    open my $stat, "<", "$path/stat" or return 0;
    local $/;
    my $line = <$stat> // "";
    return 0 unless $line =~ /^\d+ \(.*\) (\S) (?:\S+ ){5}(\d+) /s;
    return $1 ne "Z" && !($2 & 0x00200000); # PF_KTHREAD
}
sub remaining {
    while (waitpid(-1, WNOHANG) > 0) {}
    return grep { $_ ne "/proc/1" && userspace($_) } glob "/proc/[0-9]*";
}
sub report {
    for my $p (@_) {
        print "UML_STOP_TASK $p exe=", readlink("$p/exe") // "?",
              " cwd=", readlink("$p/cwd") // "?", "\n";
        for my $fd (glob "$p/fd/*") {
            print "UML_STOP_FD $fd ", readlink($fd) // "?", "\n";
        }
    }
}
report(remaining());
for my $sig ("TERM", "KILL") {
    my @targets = remaining();
    last unless @targets;
    for my $path (@targets) {
        my ($pid) = $path =~ m{^/proc/([0-9]+)$};
        kill $sig, $pid if defined $pid && $pid > 1 && userspace($path);
    }
    for (1..30) {
        last unless remaining();
        sleep 0.1;
    }
}
my @left = remaining();
report(@left);
print @left ? "UML_TASKS_LEFT\n" : "UML_TASKS_DRAINED\n";
my $synced = system("sync") == 0;
my $mounted = system("mount", "-n", "-o", "remount,ro", "/dev/ubda", "/") == 0;
open my $mounts, "<", "/proc/mounts" or die $!;
my $ro = grep { m{^\S+ / ext4 ro(?:,| )} } <$mounts>;
close $mounts;
print ($synced && $mounted && $ro ? "UML_READ_ONLY\n" : "UML_REMOUNT_FAILED\n");
syscall(142, 0xfee1dead, 0x28121969, 0x4321fedc, 0);
print "UML_POWEROFF_FAILED $!\n";
sleep 60 while 1;
