# Cambios de Git para WebStorm

Consulta cuántos archivos tienen cambios locales y qué ha cambiado en cada uno. La vista es de solo lectura y funciona con repositorios locales sin remoto.

## Instalación

Necesitas WebStorm 2025.3 o posterior, la integración Git de WebStorm habilitada y Git instalado.

1. Si partes del código fuente, ejecuta `./gradlew buildPlugin` con un JDK 21. En Windows, usa `gradlew.bat buildPlugin`.
2. En los ajustes de WebStorm, abre **Plugins**, pulsa el engranaje y elige **Install Plugin from Disk**.
3. Selecciona el ZIP del plugin en `build/distributions/` y reinicia WebStorm si te lo pide.

## Uso

Abre **Cambios de Git** desde la barra izquierda de ventanas de herramientas o desde **View → Tool Windows → Cambios de Git**. La insignia muestra el total aunque el panel esté cerrado.

- La lista incluye cambios preparados, cambios sin preparar y archivos nuevos sin seguimiento. Cada archivo cuenta una vez por repositorio.
- Cada fila muestra la ruta relativa y el estado. Si un archivo tiene cambios preparados y sin preparar, la fila muestra ambos. En proyectos con varios repositorios Git configurados, cada fila identifica su repositorio.
- Los archivos ignorados sin seguimiento y los cambios que solo están en commits quedan fuera del recuento.
- La lista y la insignia se actualizan cuando WebStorm detecta cambios en los archivos o cuando vuelves al IDE después de trabajar en otra aplicación.
- La insignia se oculta si el repositorio está limpio, si el proyecto carece de repositorios Git configurados o si falla la consulta. El panel indica cuál de estas situaciones se aplica.

## Desarrollo

Ejecuta `./gradlew test buildPlugin` para probar y empaquetar el plugin. Ejecuta `./gradlew runIde` para abrir una instancia aislada de WebStorm 2025.3.
