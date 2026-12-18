# Dark OPT

Optimizador y limpiador para Android. Trabaja con o sin Shizuku:
con Shizuku logra la optimización completa sin root; sin él,
modo lectura y ajustes manuales.

## Funciones

- **Panel**: velocímetros de RAM y CPU en vivo, uso por núcleo,
  almacenamiento y batería.
- **Optimizar**: perfiles Equilibrado, Rendimiento y Ahorro,
  animaciones y tasa de refresco, limpieza de caché y cierre de
  segundo plano.
- **Limpieza**: restos de apps desinstaladas, basura del sistema,
  cachés, duplicados, archivos grandes y fotos pesadas con
  miniaturas, análisis extendido y analizador de almacenamiento.
  Progreso real en pantalla y pausa durante el escaneo.
- **Comprimir fotos**: detecta fotos pesadas, las comprime sin
  pérdida visible, marca las optimizadas en metadatos EXIF,
  compara original contra optimizada mitad y mitad con zoom, y
  reemplaza las originales en su sitio y con su nombre.
- **Apps**: habilitar y deshabilitar apps, con candado de
  protección para las críticas del sistema.
- **Sistema**: información del dispositivo, limpieza programada
  diaria y accesos a ajustes.
- Onboarding animado de primera vez que pide los permisos.

Diseño oscuro adaptable a teléfono y tablet.

## Capturas

| Panel | Optimizar | Limpieza |
|---|---|---|
| ![Panel](docs/screenshots/panel.png) | ![Optimizar](docs/screenshots/optimizar.png) | ![Limpieza](docs/screenshots/limpieza.png) |

| Comprimir fotos | Apps |
|---|---|
| ![Comprimir fotos](docs/screenshots/comprimir-fotos.png) | ![Apps](docs/screenshots/apps.png) |

## Compilar

Requiere Android Studio con JDK 21 y SDK 37.

```
gradlew.bat assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/`.

Paquete: `com.thowilabs.darkopt`
