# InmutaVault
**Orquestador híbrido de respaldo y recuperación con inmutabilidad anti-ransomware**
InmutaVault es un sistema de respaldo y recuperación de bases de datos diseñado para resistir ataques de ransomware. A diferencia de un backup convencional, los respaldos generados por este sistema no pueden ser eliminados ni alterados, ni siquiera por un atacante que haya comprometido las credenciales administrativas del sistema de almacenamiento.

---

## Índice

- [El problema que resuelve](#el-problema-que-resuelve)
- [Arquitectura](#arquitectura)
- [Stack tecnológico](#stack-tecnológico)
- [Características principales](#características-principales)
- [Puesta en marcha](#puesta-en-marcha)
- [Uso](#uso)
- [Pruebas automatizadas](#pruebas-automatizadas)
- [Integración continua](#integración-continua)
- [Seguridad](#seguridad)
- [Limitaciones conocidas](#limitaciones-conocidas)
- [Documentación técnica completa](#documentación-técnica-completa)

---

## El problema que resuelve

En un ataque de ransomware, uno de los primeros objetivos del atacante no es solo cifrar los datos de producción, sino también destruir o alterar los respaldos existentes, eliminando así la posibilidad de recuperación sin pagar el rescate.

InmutaVault aborda este problema combinando tres mecanismos:

1. **Cifrado de extremo a extremo** (AES-256-GCM) de cada respaldo.
2. **Almacenamiento inmutable** mediante Object Locking en modo COMPLIANCE, que impide la eliminación del respaldo antes de que expire su período de retención, incluso con credenciales administrativas.
3. **Verificación de integridad criptográfica** (SHA-256) antes de cada restauración, rechazando cualquier respaldo corrupto o manipulado.

---

## Arquitectura

El sistema se compone de cuatro servicios containerizados:

```
                    ┌─────────────────────┐
                    │   inmutavault-app    │
                    │   (Spring Boot)      │
                    └──────────┬───────────┘
                               │
              ┌────────────────┼────────────────┐
              │                │                 │
    ┌─────────▼──────┐ ┌───────▼────────┐ ┌──────▼─────────────┐
    │   db-origen     │ │  minio-storage  │ │ docker-socket-proxy │
    │   (MySQL 8.0)   │ │  (Object Lock)  │ │  (acceso filtrado)  │
    └─────────────────┘ └─────────────────┘ └─────────────────────┘
```

**Flujo de respaldo:** `mysqldump` (vía `docker exec`) → cifrado AES-256-GCM → cálculo de hash SHA-256 → carga multiparte a MinIO. Todo el proceso ocurre en flujo continuo (streaming): en ningún momento el respaldo completo se materializa en memoria RAM.

**Flujo de restauración:** descarga del objeto cifrado → verificación de integridad SHA-256 contra el hash almacenado → descifrado → `mysql` (vía `docker exec`). Si la verificación de integridad falla, la restauración se aborta antes de tocar la base de datos.

---

## Stack tecnológico

| Componente | Tecnología | Motivo |
|---|---|---|
| Backend | Java 21 / Spring Boot 3.5 | Manejo maduro de streams de E/S y ecosistema probado para S3/JDBC |
| Base de datos origen | MySQL 8.0 | Extracción consistente vía `mysqldump --single-transaction` |
| Almacenamiento inmutable | MinIO (compatible S3) | Soporte nativo de Object Locking en modo COMPLIANCE |
| Infraestructura | Docker / Docker Compose | Aislamiento, reproducibilidad y compatibilidad con mitigaciones de seguridad |
| Cifrado | AES-256-GCM (JDK estándar) | Cifrado autenticado, detecta manipulación sin depender de librerías externas |
| Integridad | SHA-256 (JDK estándar) | Verificación estándar de integridad de archivos |
| Autenticación | Spring Security + API Key | Comparación timing-safe, adecuada para acceso máquina a máquina |
| Rate limiting | Bucket4j | Token bucket, protección contra fuerza bruta y sobrecarga |
| Notificaciones | Discord Webhooks | Alerta activa ante fallos de respaldo |

---

## Características principales

- Pipeline de respaldo y restauración en flujo continuo, sin carga completa en memoria.
- Almacenamiento inmutable con retención COMPLIANCE de 30 días.
- Verificación de integridad SHA-256 previa a cada restauración.
- Autenticación por API Key con comparación en tiempo constante.
- Limitación de tasa de peticiones (5 peticiones/minuto).
- Gestión de la clave de cifrado mediante Docker Secrets (no expuesta como variable de entorno).
- Mitigación del riesgo de acceso al daemon de Docker mediante `docker-socket-proxy`.
- Reintentos automáticos con espera progresiva ante fallos transitorios.
- Notificaciones activas de fallo vía Discord.
- Respaldos automáticos programados (diarios).
- Suite de pruebas automatizadas (unitarias, integración y manejo de errores).
- Integración continua con GitHub Actions.

---

## Puesta en marcha

### Requisitos previos

- Docker y Docker Compose
- Java 21 (solo si se desea ejecutar fuera de contenedores)

### Configuración

1. Clona el repositorio:

   ```bash
   git clone https://github.com/FlixDev0/inmutavault.git
   cd inmutavault
   ```

2. Copia la plantilla de variables de entorno y complétala con valores reales:

   ```bash
   cp .env.example .env
   ```

3. Genera las claves de cifrado y de API (AES-256 en Base64):

   ```powershell
   $bytes = New-Object byte[] 32
   [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
   [Convert]::ToBase64String($bytes)
   ```

4. Crea la carpeta de secretos y el archivo con la clave de cifrado:

   ```bash
   mkdir secrets
   echo "TU_CLAVE_AES_BASE64" > secrets/backup_aes_key.txt
   ```

5. Levanta el entorno completo:

   ```bash
   docker compose up -d --build
   ```

6. Crea el bucket con Object Locking (solo la primera vez):

   ```bash
   mc alias set local-minio http://localhost:9000 <MINIO_ROOT_USER> <MINIO_ROOT_PASSWORD>
   mc mb --with-lock local-minio/backups-inmutables
   mc retention set --default COMPLIANCE 30d local-minio/backups-inmutables
   ```

---

## Uso

### Ejecutar un respaldo manual

```bash
curl -X POST http://localhost:8080/backup/run \
  -H "X-API-Key: TU_API_KEY"
```

### Restaurar un respaldo

```bash
curl -X POST "http://localhost:8080/backup/restore?objectKey=NOMBRE_DEL_OBJETO" \
  -H "X-API-Key: TU_API_KEY"
```

Los respaldos automáticos programados se ejecutan diariamente a las 02:00 (hora local del contenedor, configurada en America/Santiago), sin intervención manual.

---

## Pruebas automatizadas

El proyecto incluye 9 pruebas automatizadas:

- **Unitarias** (5): cifrado AES-256-GCM y cálculo de resumen SHA-256.
- **Integración** (1): ciclo completo de respaldo y restauración contra infraestructura real (MySQL y MinIO en ejecución).
- **Manejo de errores** (2): credenciales incorrectas y restauración de un objeto inexistente.
- **Contexto de aplicación** (1): carga correcta del contexto de Spring Boot.

Ejecutar la suite completa:

```bash
./mvnw test
```

> Las pruebas de integración requieren Docker Compose corriendo (MySQL y MinIO saludables).

---

## Integración continua

Cada `push` a la rama `main` dispara un flujo de trabajo de GitHub Actions que:

1. Levanta MySQL y MinIO como servicios reales (no simulados).
2. Configura el bucket con Object Locking.
3. Ejecuta la suite completa de pruebas.

Definido en [`.github/workflows/ci.yml`](.github/workflows/ci.yml).

---

## Seguridad

| Medida | Descripción |
|---|---|
| Cifrado | AES-256-GCM sobre cada respaldo, clave gestionada mediante Docker Secrets |
| Integridad | Verificación SHA-256 obligatoria antes de restaurar |
| Autenticación | API Key con comparación timing-safe (`MessageDigest.isEqual`) |
| Rate limiting | Máximo 5 peticiones por minuto a los endpoints administrativos |
| Aislamiento de Docker | Acceso al daemon de Docker mediado por `docker-socket-proxy`, que solo permite operaciones de `exec` |
| Notificación de incidentes | Alerta automática vía Discord ante fallos de respaldo o restauración |
| Resiliencia | Timeout de 60 segundos y reintentos con espera progresiva ante fallos transitorios |

Para el detalle completo de cada mecanismo, su justificación técnica y la evidencia empírica de su funcionamiento, ver la documentación técnica completa.

---

## Limitaciones conocidas

- **Sin replicación fuera del sitio (offsite):** la inmutabilidad protege contra destrucción lógica malintencionada, no contra la pérdida física del servidor completo. Ver la documentación técnica para el detalle de esta decisión de alcance.
- **Verificación de integridad en restauración:** requiere descargar el objeto cifrado completo antes de descifrar, lo cual constituye una excepción puntual al procesamiento en flujo continuo aplicado en el resto del sistema.
- **Gestión de secretos sin rotación automática:** Docker Secrets mejora la exposición de la clave de cifrado frente a variables de entorno, pero no incluye rotación ni auditoría de acceso.

---

## Documentación técnica completa

Este README ofrece una visión general del proyecto. La documentación técnica completa, incluyendo justificación detallada de cada decisión de diseño, medidas de seguridad, limitaciones y evidencia empírica de las pruebas realizadas, se encuentra en el documento de tesis del proyecto.

---

## Autor

**Juan Manuel Pizarro**
Ingeniería en Informática
[LinkedIn](https://linkedin.com/in/jmpizarro) · [GitHub](https://github.com/FlixDev0)
