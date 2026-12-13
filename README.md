# kmp-desktop

Proyecto base de **Kotlin Multiplatform** con **Compose Multiplatform** para desktop (JVM).

## Requisitos

- JDK 17 o superior (se usa Temurin 21).
- Gradle Wrapper incluido (no necesitas instalar Gradle).

## Estructura

```
kmp-desktop/
├── settings.gradle.kts          # Configuración de repositorios y módulos
├── build.gradle.kts             # Plugins de Kotlin Multiplatform y Compose
├── gradle.properties            # Ajustes de Gradle
├── gradlew / gradlew.bat        # Wrapper de Gradle
└── composeApp/
    ├── build.gradle.kts         # Configuración del módulo y empaquetado desktop
    └── src/
        ├── commonMain/kotlin/org/example/app/App.kt   # UI compartida (multiplataforma)
        └── jvmMain/kotlin/org/example/app/main.kt     # Punto de entrada de desktop
```

## Comandos

Compilar:

```bash
./gradlew build
```

Ejecutar la app de desktop:

```bash
./gradlew :composeApp:run
```

Empaquetar distribución nativa (genera .deb / .rpm en `composeApp/build/compose/binaries/`):

```bash
./gradlew :composeApp:packageDistributionForCurrentOS
```

## Notas

- La UI vive en `commonMain`, así que puedes reutilizarla en otros targets
  (Android, iOS, Web) agregándolos al bloque `kotlin { }`.
- El punto de entrada de desktop está en `jvmMain` (`main.kt`).
- Para cambiar el nombre, versión o formatos de empaquetado, edita
  `composeApp/build.gradle.kts` en el bloque `compose.desktop.application`.