#!/bin/bash
# Script para ejecutar la app con Mesa (software rendering)
# Evita el crash de NVIDIA/Skiko con el driver 620.85.02

export __GLX_VENDOR_LIBRARY_NAME=mesa
export LIBGL_ALWAYS_SOFTWARE=1

cd "$(dirname "$0")"
./gradlew :composeApp:run "$@"