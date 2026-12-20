# Remover tests Python antes del release

## Estado
- [ ] Eliminar directorio tools/tests/

## Comando
```bash
# Desde el directorio raíz del proyecto
rmdir /s /q "C:\Users\ikerm\Desktop\mod\rtx-remix-minecraft\tools\tests"
```

## Razon
Los tests de Python son de desarrollo y no forman parte del JAR de release del mod.

## Nota
Verificar que no queden otros archivos de test en tools/ antes del commit final.