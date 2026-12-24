# Tailscale features the app does not use; leaving them out makes the library smaller.
TAGS=$(printf 'ts_omit_%s,' \
  ace acme advertiseexitnode advertiseroutes androidbin appconnectors aws bird captiveportal capture \
  cliconndiag clientupdate cloud colorable completion completion_scripts conn25 connreject dbus debug \
  debugeventbus debugportmapper desktop_sessions doctor drive exitnodehealth favorites flashappliance \
  hujsonconf identityfederation iptables kube linkspeed linuxdnsfight logtail netlog networkmanager \
  oauthkey osrouter peerapiserver portlist posture qrcodes relayserver remoteconfig resolved sdnotify \
  serve ssh synology syslog syspolicy systray taildrop tap tpm tundevstats unixsocketidentity \
  useexitnode wakeonlan webbrowser webclient)
TAGS=${TAGS%,}
