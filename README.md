# Cambios de Git para WebStorm

Consulta cuántos archivos tienen cambios locales y qué ha cambiado en cada uno. La vista es de solo lectura y funciona con repositorios locales sin remoto.

## Instalación con un comando

Necesitas WebStorm 2025.3 o posterior, Git 2.32 o posterior instalado de forma nativa y la integración Git de WebStorm habilitada. Para instalar desde el código fuente, necesitas también un JDK 21. Comprueba con `git --version` y `javac -version` que la terminal los encuentra.

Cierra WebStorm y abre una terminal en la carpeta del repositorio. Ejecuta el comando de tu sistema.

| Sistema | Comando |
| --- | --- |
| Windows (PowerShell) | `.\gradlew.bat installPlugin` |
| macOS o Ubuntu | `./gradlew installPlugin` |

El comando compila e instala el plugin en el perfil de usuario de WebStorm 2025.3. La primera ejecución descarga las dependencias de compilación. Abre WebStorm al terminar y busca **Cambios de Git**.

- Para instalarlo en otra versión, añade `-PwebstormVersion=2026.1` con la versión mayor que aparece en **Help → About**. Por ejemplo, usa `2026.1` para WebStorm `2026.1.2`.
- Si WebStorm usa una carpeta de plugins personalizada, consulta su ruta en **Help → Diagnostic Tools → Special Files and Folders**. Añade `"-PwebstormPluginsDir=RUTA"` y sustituye `RUTA` por esa ruta completa.
- Para actualizar esta instalación, cierra WebStorm y ejecuta el mismo comando con el código actualizado. El instalador identifica y sustituye el JAR del plugin y conserva el resto de la carpeta.

### Instalación desde un ZIP

Si ya tienes el ZIP del plugin, abre **Settings → Plugins**, pulsa el engranaje y elige **Install Plugin from Disk**. Selecciona el ZIP y reinicia WebStorm si te lo pide. Puedes generar el ZIP en `build/distributions/` con `./gradlew buildPlugin` en macOS o Ubuntu, o con `.\gradlew.bat buildPlugin` en Windows.

## Uso

Abre **Cambios de Git** desde la barra izquierda de ventanas de herramientas o desde **View → Tool Windows → Cambios de Git**. La insignia muestra el total aunque el panel esté cerrado y es roja por defecto.

Para personalizar la insignia, abre **Ajustes → Herramientas → Cambios de Git** (**Settings → Tools → Cambios de Git**). Pulsa el botón de **Color de fondo** para elegir un color y selecciona **Pequeño**, **Normal** o **Grande** en **Tamaño**. Pulsa **Aplicar** para ver el cambio en la barra. WebStorm conserva ambas preferencias en el mismo perfil al reiniciar.

- La lista incluye cambios preparados, cambios sin preparar y archivos nuevos sin seguimiento. Cada archivo cuenta una vez por repositorio.
- Cada fila muestra la ruta relativa y el estado. Si un archivo tiene cambios preparados y sin preparar, la fila muestra ambos. En proyectos con varios repositorios Git configurados, cada fila identifica su repositorio.
- Haz clic en una fila o selecciónala y pulsa **Enter** para abrir la copia de trabajo en el editor. También puedes elegir **Abrir archivo** en el menú contextual.
- Abre el menú contextual con el botón derecho, **Mayús+F10** o la tecla de menú contextual. **Comparar cambios preparados** compara el último commit (HEAD) con el índice. **Comparar cambios sin preparar** compara el índice con la copia de trabajo guardada.
- Si la fila tiene ambos tipos de cambios, el menú ofrece las dos comparaciones. Un archivo sin seguimiento se compara como una adición. Para un archivo eliminado, el menú deshabilita **Abrir archivo** si falta la copia de trabajo. La comparación muestra la eliminación si la revisión anterior está disponible.
- Las comparaciones indican los cambios de modo, como activar o quitar el permiso de ejecución. Son de solo lectura y admiten hasta 20 MiB por lado. Si falta una revisión o WebStorm no puede mostrar la comparación, aparece un aviso.
- La lista y la insignia excluyen los archivos sin seguimiento ignorados por Git, incluidos los de carpetas ignoradas y los que coinciden con reglas globales. También excluyen los cambios que solo están en commits.
- El repositorio padre muestra los cambios de referencia de un submódulo. Para ver los archivos modificados dentro del submódulo, configúralo como raíz Git de WebStorm.
- La lista y la insignia se actualizan cuando WebStorm detecta cambios en los archivos, el índice o el repositorio, o al volver al IDE desde otra aplicación.
- La insignia se oculta si el repositorio está limpio, si el proyecto carece de repositorios Git configurados o si falla la consulta. La consulta falla si una raíz configurada deja de estar disponible o si Git necesita ejecutar un filtro o descargar un objeto.

## Desarrollo

Ejecuta `./gradlew test buildPlugin` para probar y empaquetar el plugin. Ejecuta `./gradlew runIde` para abrir una instancia aislada de WebStorm 2025.3.
