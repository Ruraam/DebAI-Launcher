#!/usr/bin/perl
# SPDX-License-Identifier: MIT
use strict;
use warnings;
use IO::Handle;
use Socket qw(AF_UNIX SOCK_DGRAM sockaddr_un);
use IO::Select;
use POSIX;
use Fcntl qw(O_NONBLOCK);
use MIME::Base64 qw(encode_base64 decode_base64);
use JSON::PP ();

my $json = JSON::PP->new->canonical(1);
my $sel = IO::Select->new;
my %jobs;
my %byfd;
my $stdin_buf = "";
my $payload = "";

$SIG{PIPE} = 'IGNORE';
STDOUT->autoflush(1);
if (defined $ARGV[0]) {
    system("stty -F $ARGV[0] raw -echo 2>/dev/null");
    open(my $devfh, "+<", $ARGV[0]) or die "open $ARGV[0]: $!";
    STDIN->fdopen($devfh, "<");
    STDOUT->fdopen($devfh, ">");
    STDOUT->autoflush(1);
} else {
    system("stty -echo 2>/dev/null");
}

sub emit {
    my ($frame) = @_;
    my $line = "@@" . encode_base64($json->encode($frame), "") . "\n";
    write_line($line);
}

sub write_line {
    my ($line) = @_;
    my $offset = 0;
    while ($offset < length $line) {
        my $n = syswrite(STDOUT, $line, length($line) - $offset, $offset);
        if (!defined $n && ($!{EAGAIN} || $!{EINTR})) {
            IO::Select->new(\*STDOUT)->can_write(1);
            next;
        }
        drain() unless $n;
        $offset += $n;
    }
}

sub frame {
    my ($t, $id, $data, $exit) = @_;
    my $f = { t => $t };
    $f->{id} = $id if defined $id;
    $f->{data} = encode_base64($data, "") if defined $data;
    $f->{exit} = $exit if defined $exit;
    emit($f);
}

sub set_nonblock {
    my ($fh) = @_;
    my $flags = fcntl($fh, F_GETFL, 0);
    fcntl($fh, F_SETFL, $flags | O_NONBLOCK) if defined $flags;
}

sub default_env {
    my ($env) = @_;
    return (
        HOME => "/root",
        USER => "root",
        LOGNAME => "root",
        LANG => "C.UTF-8",
        TERM => "xterm-256color",
        BROWSER => "/usr/lib/debai/bin/xdg-open",
        PATH => "/usr/lib/debai/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/.local/bin:/root/.local/share/mise/shims",
        DBUS_SESSION_BUS_ADDRESS => "unix:path=/run/user/0/bus",
        WAYLAND_DISPLAY => "wayland-0",
        XDG_RUNTIME_DIR => "/run/user/0",
        %{$env || {}},
    );
}

sub child_session {
    defined POSIX::setsid() or POSIX::_exit(127);
    $SIG{$_} = 'DEFAULT' for qw(INT QUIT HUP TERM PIPE TSTP TTIN TTOU WINCH);
    POSIX::sigprocmask(SIG_SETMASK, POSIX::SigSet->new()) or POSIX::_exit(127);
}

sub spawn {
    my ($id, $argv, $cwd, $env) = @_;
    my %saved = %ENV;
    %ENV = default_env($env);
    pipe(my $in_r, my $in_w) or die "pipe $!";
    pipe(my $out_r, my $out_w) or die "pipe $!";
    pipe(my $err_r, my $err_w) or die "pipe $!";
    my $pid = fork();
    die "fork $!" unless defined $pid;
    if ($pid == 0) {
        child_session();
        if (defined $cwd && length $cwd) {
            chdir($cwd) or do { print STDERR "chdir $cwd failed: $!\n"; POSIX::_exit(127); };
        }
        open(STDIN, "<&", $in_r);
        open(STDOUT, ">&", $out_w);
        open(STDERR, ">&", $err_w);
        for my $fd (3 .. 255) { POSIX::close($fd); }
        exec(@{$argv}) or do { print STDERR "exec failed: $!\n"; POSIX::_exit(127); };
    }
    close($in_r);
    close($out_w);
    close($err_w);
    my ($in, $out, $err) = ($in_w, $out_r, $err_r);
    %ENV = %saved;
    set_nonblock($in);
    set_nonblock($out);
    set_nonblock($err);
    $in->autoflush(1);
    my $job = {
        id => $id, pid => $pid, in => $in, out => $out, err => $err,
        out_eof => 0, err_eof => 0, exit => undef, kill_at => undef,
    };
    $jobs{$id} = $job;
    $sel->add($out);
    $sel->add($err);
    $byfd{fileno($in)} = [$job, "in"];
    $byfd{fileno($out)} = [$job, "out"];
    $byfd{fileno($err)} = [$job, "err"];
    return $job;
}

sub spawn_pty {
    my ($id, $script, $rows, $cols, $cwd, $env) = @_;
    open(my $master, "+>", "/dev/ptmx") or die "ptmx: $!";
    my $ptnbuf = "\0" x 4;
    ioctl($master, 0x80045430, $ptnbuf) or die "TIOCGPTN: $!";
    my $ptn = unpack("I", $ptnbuf);
    my $unlock = pack("I", 0);
    ioctl($master, 0x40045431, $unlock) or die "TIOCSPTLCK: $!";
    my $winsz = pack("S4", $rows, $cols, 0, 0);
    ioctl($master, 0x5414, $winsz) or die "TIOCSWINSZ: $!";
    my %saved = %ENV;
    %ENV = default_env($env);
    my $pid = fork();
    die "fork $!" unless defined $pid;
    if ($pid == 0) {
        child_session();
        open(my $slave, "+>", "/dev/pts/$ptn") or POSIX::_exit(127);
        my $ctty = pack("I", 0);
        ioctl($slave, 0x540E, $ctty);
        if (defined $cwd && length $cwd) {
            chdir($cwd) or do { print STDERR "chdir $cwd failed: $!\n"; POSIX::_exit(127); };
        }
        open(STDIN, "<&", $slave);
        open(STDOUT, ">&", $slave);
        open(STDERR, ">&", $slave);
        for my $fd (3 .. 255) { POSIX::close($fd); }
        exec("/bin/bash", "--noprofile", "--norc", "-c", $script)
            or do { print STDERR "exec failed: $!\n"; POSIX::_exit(127); };
    }
    %ENV = %saved;
    set_nonblock($master);
    $master->autoflush(1);
    my $job = {
        id => $id, pid => $pid, in => $master, out => $master, err => undef,
        out_eof => 0, err_eof => 1, exit => undef, kill_at => undef, pty => 1,
    };
    $jobs{$id} = $job;
    $sel->add($master);
    $byfd{fileno($master)} = [$job, "out"];
    return $job;
}

sub finish_if_done {
    my ($job) = @_;
    return unless defined $job->{exit} && $job->{out_eof} && $job->{err_eof};
    frame("end", $job->{id}, undef, $job->{exit});
    delete $byfd{fileno($_)} for grep { $_ && defined fileno($_) } ($job->{in}, $job->{out}, $job->{err});
    close($job->{out}) if $job->{out};
    close($job->{err}) if $job->{err};
    close($job->{in}) if $job->{in} && $job->{in} != $job->{out};
    delete $jobs{$job->{id}};
}

sub reap {
    while (1) {
        my $pid = waitpid(-1, WNOHANG);
        last if $pid <= 0;
        my $status = $?;
        my $code = POSIX::WIFEXITED($status) ? POSIX::WEXITSTATUS($status)
            : (POSIX::WIFSIGNALED($status) ? -POSIX::WTERMSIG($status) : -1);
        for my $job (values %jobs) {
            $job->{exit} = $code if $job->{pid} == $pid;
        }
    }
}

sub kill_job {
    my ($job, $sig) = @_;
    return if !$job || defined $job->{exit};
    kill($sig, -$job->{pid}) || kill($sig, $job->{pid});
}

sub drain {
    for my $job (values %jobs) {
        kill_job($job, "TERM") unless defined $job->{exit};
        close($job->{in}) if $job->{in};
    }
    for (1..20) {
        reap();
        last unless grep { !defined $_->{exit} } values %jobs;
        select undef, undef, undef, 0.1;
    }
    for my $job (values %jobs) {
        next if defined $job->{exit};
        kill_job($job, "KILL");
        waitpid($job->{pid}, 0);
    }
    %byfd = ();
    %jobs = ();
    frame("bye", $_[0], undef, undef) if defined $_[0];
    exit 0;
}

sub handle_frame {
    my ($text) = @_;
    my $req = eval { $json->decode($text) };
    if (!$req || ref $req ne "HASH" || !$req->{t}) {
        frame("err", "", "bad frame");
        return;
    }
    my $t = $req->{t};
    my $id = $req->{id} // "";
    if ($t eq "req") {
        my $script = decode_base64($req->{script} // "");
        my $cwd = defined $req->{cwd} ? decode_base64($req->{cwd}) : undef;
        my $env = {};
        if ($req->{env}) {
            for my $k (keys %{$req->{env}}) {
                my $v = $req->{env}{$k};
                $env->{$k} = defined $v ? decode_base64($v) : undef;
            }
        }
        spawn($id, ["/bin/bash", "--noprofile", "--norc", "-c", $script], $cwd, $env);
    } elsif ($t eq "pty") {
        my $script = decode_base64($req->{script} // "");
        my $rows = int($req->{rows} // 24);
        my $cols = int($req->{cols} // 80);
        spawn_pty($id, $script, $rows, $cols, undef, {});
    } elsif ($t eq "ptin") {
        my $job = $jobs{$id};
        if ($job && $job->{in}) {
            $job->{input} .= decode_base64($req->{data} // "");
        }
    } elsif ($t eq "pwin") {
        my $job = $jobs{$id};
        if ($job && $job->{pty} && $job->{out}) {
            my $rows = int($req->{rows} // 24);
            my $cols = int($req->{cols} // 80);
            my $winsz = pack("S4", $rows, $cols, 0, 0);
            ioctl($job->{out}, 0x5414, $winsz);
        } else {
            frame("err", $id, "resize-unsupported");
        }
    } elsif ($t eq "ptclose") {
        my $job = $jobs{$id};
        if ($job && $job->{pty} && $job->{out}) {
            $sel->remove($job->{out});
            delete $byfd{fileno($job->{out})};
            close($job->{out});
            $job->{out} = undef;
            $job->{in} = undef;
            $job->{out_eof} = 1;
            kill_job($job, "TERM");
            $job->{kill_at} = time;
        }
    } elsif ($t eq "kill") {
        my $job = $jobs{$id};
        if ($job) {
            kill_job($job, "TERM");
            $job->{kill_at} = time;
        }
    } elsif ($t eq "ping") {
        frame("pong", $id, undef, undef);
    } elsif ($t eq "quit") {
        drain($id);
    } else {
        frame("err", $id, "unknown frame $t");
    }
}

my $open_path = "/run/user/0/debai-open.sock";
my $browser;
if (defined $ARGV[0] && -d "/run/user/0") {
    unlink $open_path if -S $open_path;
    if (socket($browser, AF_UNIX, SOCK_DGRAM, 0) && bind($browser, sockaddr_un($open_path))) {
        chmod 0600, $open_path;
        $sel->add($browser);
    } else {
        undef $browser;
    }
}

emit({ t => "hello", v => 1 });
set_nonblock(\*STDIN);
$sel->add(\*STDIN);

while (1) {
    my $writers = IO::Select->new;
    for my $job (values %jobs) {
        $writers->add($job->{in}) if $job->{in} && length($job->{input} // "");
    }
    my ($reads, $writes) = IO::Select->select($sel, $writers, undef, 0.1);
    for my $fh (@{$writes || []}) {
        my ($job) = @{$byfd{fileno($fh)}};
        my $n = syswrite($fh, $job->{input});
        if (!defined $n && !$!{EAGAIN} && !$!{EWOULDBLOCK} && !$!{EINTR}) { $job->{input} = ""; }
        substr($job->{input}, 0, $n, "") if $n;
    }
    my @ready = @{$reads || []};
    for my $fh (@ready) {
        next unless defined fileno($fh);
        if ($browser && fileno($fh) == fileno($browser)) {
            my $url = "";
            if (defined recv($fh, $url, 8193, 0) && length($url) <= 8192) {
                frame("browser", undef, $url);
            }
            next;
        }
        if (fileno($fh) == fileno(\*STDIN)) {
            my $chunk = "";
            my $n = sysread($fh, $chunk, 8192);
            if (!defined $n) {
                next if $!{EAGAIN} || $!{EWOULDBLOCK};
                drain();
            }
            if ($n == 0) { drain(); }
            $stdin_buf .= $chunk;
            while ($stdin_buf =~ s/\A([^\n]*)\n//) {
                my $line = $1;
                if ($line =~ /\A@([+!])([A-Za-z0-9+\/=]+)\z/) {
                    my $last = $1 eq "!";
                    $payload .= $2;
                    write_line('@OK' . "\n");
                    next unless $last;
                    $line = '@@' . $payload;
                    $payload = "";
                }
                next unless $line =~ /\A@@(.+)\z/;
                handle_frame(decode_base64($1));
            }
        } else {
            my ($job, $which) = @{$byfd{fileno($fh)} || []};
            next unless $job;
            my $chunk = "";
            my $n = sysread($fh, $chunk, 8192);
            if (defined $n && $n > 0) {
                frame($which, $job->{id}, $chunk, undef);
            } elsif (!defined $n && ($!{EAGAIN} || $!{EINTR})) {
                next;
            } else {
                if ($which eq "out") { $job->{out_eof} = 1; } else { $job->{err_eof} = 1; }
                $sel->remove($fh);
            }
        }
    }
    reap();
    for my $job (values %jobs) {
        if (defined $job->{kill_at} && time - $job->{kill_at} >= 2 && !defined $job->{exit}) {
            kill_job($job, "KILL");
            $job->{kill_at} = undef;
        }
        finish_if_done($job);
    }
}
