#!/usr/bin/env bash
# Prints the classpath separator the java on this machine expects: ';' on Windows, ':' everywhere else.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) printf ';' ;;
  *) printf ':' ;;
esac
