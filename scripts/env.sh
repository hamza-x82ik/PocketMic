# Source this file to use the project-local tools: . scripts/env.sh
_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [ -d "$_root/.tools/dotnet" ]; then
  export DOTNET_ROOT="$_root/.tools/dotnet" PATH="$_root/.tools/dotnet:$PATH"
fi
if [ -d "$_root/.tools/jdk" ]; then
  JAVA_HOME="$(cygpath -w "$(ls -d "$_root"/.tools/jdk/*/ | head -1)")"; export JAVA_HOME
  # Java cannot open its internal sockets below a shortened temp path such as C:\Users\NAME~1.
  mkdir -p "$_root/.tools/tmp"
  JAVA_TOOL_OPTIONS="\"-Djdk.net.unixdomain.tmpdir=$(cygpath -w "$_root/.tools/tmp")\""; export JAVA_TOOL_OPTIONS
fi
# The last one: dotnet must not create a development certificate for websites on this computer.
export DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_NOLOGO=1 DOTNET_GENERATE_ASPNET_CERTIFICATE=false
unset _root
