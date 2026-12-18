# AGENTS.md — Dark OPT

## Regla de proyecto: siempre mostrar qué está haciendo la app

Toda operación que tarde más que un instante (escaneo, compresión,
borrado, limpieza, carga de listas) debe mostrar en pantalla:

1. Una animación visible mientras trabaja (radar, anillo de progreso,
   skeleton con shimmer o spinner), nunca una pantalla estática.
2. Un texto que diga exactamente qué está haciendo en ese momento
   (ej. "Eliminando original: IMG_1234.jpg", "Calculando MD5 en
   Download y DCIM…"), actualizado conforme avanza.
3. Progreso medible cuando se pueda: porcentaje, x de y o barra.
4. Al terminar, un mensaje claro del resultado.

Si una acción no puede mostrar progreso real, al menos animación +
texto de la acción en curso. La app nunca debe dar la impresión de
estar congelada o de no estar haciendo nada.

## Otras reglas

- Control de versiones: commit por cada cambio, mensaje en español.
- Botones que inician un proceso se convierten en detener/pausar;
  no inventar botones extra que roben espacio.
- Nada destructivo sin confirmación explícita del usuario.
- Apps críticas del sistema nunca se pueden deshabilitar.
