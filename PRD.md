# PRD — Otimização de Memória (Docker/VPS), Compatibilidade `commons-utils`, Resiliência WebClient e Alinhamento de CI/CD (`caderneta-dashboard-services`)

**Versão:** 1.0  
**Data:** 2026-11-27  
**Aplicação:** `caderneta-dashboard-services` / `dashboard-bff` (`v1.0.20`, Spring Boot `3.4.5`, Java `21`)  
**Referência Base:** `fatura-service/PRD.md` e commits `46c63f59` e `06cc8e05` de `fatura-service`  
**Responsável pela Análise:** Engenharia / Arquitetura de Software  
**Escopo:** Diagnóstico completo do código-fonte, dependências (`commons-utils:1.0.26112026171227`, `commons-security:1.0.25102026072710`), infraestrutura Docker/VPS (`Dockerfile`, `infra/prod/config.json`, `application.yml`) e workflows de CI/CD no GitHub Actions para resolver:
1. **Quebra de inicialização pós-atualização de `commons-utils`** (`NoClassDefFoundError` em `ApplicationTests.contextLoads()`);
2. **Alto consumo de memória (RSS) no container Docker (`800m` RAM / `1G` Swap)** em produção na VPS;
3. **Problemas estruturais de performance, memória, resiliência e bugs** na camada `WebClient`, `Resilience4j` e `Services`;
4. **Divergências e riscos no fluxo de deploy no GitHub Actions** em comparação ao `fatura-service`.

---

## 1. Resumo Executivo

A análise ponta a ponta do `caderneta-dashboard-services` (BFF reativo/híbrido responsável por agregar chamadas ao `fatura-service`), cruzada com o PRD e os dois últimos commits do `fatura-service` (`46c63f59` e `06cc8e05`), revelou **problemas críticos que impactam imediatamente a subida da aplicação, o consumo de memória no container de `800m` e a confiabilidade do deploy em produção**.

### Principais Achados

| Área | Severidade | Achado Principal |
|---|---|---|
| **Compatibilidade `commons-utils`** | **BLOQUEANTE (P0)** | A atualização já feita para `commons-utils:1.0.26112026171227` tornou `org.reflections`, `ehcache` e `software.amazon.awssdk:ssm` opcionais (`<optional>true</optional>`). **`ApplicationTests.contextLoads()` já falha** com `ClassNotFoundException: org.reflections.Configuration`. Além disso, `@EnableCache` importa `EhCacheFactory` e `@EnableSecurity` exige `software.amazon.awssdk:ssm` — exatamente o cenário resolvido no commit `46c63f59` do `fatura-service`. |
| **JVM / Container / Dockerfile / APM** | **CRÍTICA** | Container limitado a `800m` RAM (`1G` swap, `1.0` vCPU) rodando **sem nenhuma flag de memória da JVM/Netty**, usando imagem de build pesada (`maven:3-amazoncorretto-21 AS build`) **sem multi-stage** e com **`--platform=$BUILDPLATFORM` quebrando o build `linux/arm64`**, sem configuração de timezone (`America/Sao_Paulo`) e com **Elastic APM Agent 1.50.0** em 100% de amostragem. |
| **WebClient / Netty Off-Heap** | **CRÍTICA** | `WebClientConfig.logResponse()` faz `bodyToMono(String.class)` em **100% das respostas (inclusive `2xx`)** e reconstrói um novo `ClientResponse` em memória — triplicando a alocação de Heap, quebrando streaming do `Flux` em `/reports` e sujeitando a aplicação a `DataBufferLimitException` (>256KB). Além disso, usa `TcpClient.create()` (deprecado), sem `ConnectionProvider` (default 500 conexões sem idle eviction) e com `ReadTimeoutHandler` fixo no canal em pool (causa `PrematureCloseException`). |
| **Arquitetura Híbrida (Tomcat + Netty)** | **ALTA** | `pom.xml` declara `spring-boot-starter-webflux` + `springdoc-openapi-starter-webflux-ui:2.5.0`, mas `commons-utils` puxa transitivamente `spring-boot-starter-web` (Tomcat). O app sobe em modo **Servlet/Tomcat (default 200 threads)** enquanto mantém **3 stacks Netty** (Reactor Netty `WebClient`, Lettuce Redis e AWS Netty NIO transitivo) disputando os `800m`. `springdoc 2.5.0` ainda é incompatível com Spring Boot `3.4.5` e fica habilitado em produção. |
| **Bugs Funcionais & Resiliência** | **ALTA** | 1) `ResilienceConfig` configura `CircuitBreaker` e `TimeLimiter`, mas **`FaturaClient` e `FaturaRecuperadaClient` nunca os utilizam** (código morto). 2) `FaturaRecuperadaClient.getFaturasPorMes()` retorna `Mono.empty()` no fallback, fazendo `Mono.zip(...)` em `DashboardServiceImpl` descartar todas as outras 4 respostas e retornar **`null` (`200 OK` vazio)**. 3) `.block()` sem timeout em `DashboardServiceImpl` e `DashboardFaturaServiceImpl`. 4) Possível `NPE` / índice negativo (`Math.abs(Integer.MIN_VALUE)`) em `enrichWithIconAndColor`. |
| **Deploy GitHub Actions (`execute-deploy.yml`)** | **ALTA** | Os workflows de CI, develop, release, main e rollback estão alinhados ao `fatura-service`, mas **`execute-deploy.yml` está desatualizado na rotina de troca de container**: usa `docker ps -q` (ignora container parado), não limpa `${APP_NAME}_old` antes do `rename` e não possui salvaguarda `docker rm -f "$APP_NAME"` — causando falha de deploy por conflito de nome. |

---

## 2. Visão Geral da Arquitetura Atual e Pontos de Pressão

```mermaid
flowchart TD
    Client["Front-end / Cliente"] -->|HTTP REST| Tomcat["Tomcat Embedded (via commons-utils / web)<br/>default: max 200 threads, -Xss 1MB"]
    Tomcat --> Sec["@EnableSecurity (commons-security)<br/>SSM + Redis + JJWT 0.11/0.12 conflitante"]
    Sec --> AOP["@MethodLoggable + Elastic APM Agent 1.50.0 (100% sample)"]
    AOP --> Ctrl["DashboardController & DashboardFaturaController"]

    Ctrl --> Svc["DashboardServiceImpl / DashboardFaturaServiceImpl<br/>(.block() sem timeout, Mono.zip vulneravel a Mono.empty, parallel() em 1 vCPU)"]
    Svc --> Clients["FaturaClient & FaturaRecuperadaClient<br/>(Retry 3x SEM CircuitBreaker ativo!)"]
    Clients --> WC["WebClientConfig<br/>(TcpClient deprecado, sem ConnectionProvider, ReadTimeoutHandler em pool)<br/>logResponse() faz buffer 3x de TODOS os bodies!"]
    WC -->|"Até 5 chamadas paralelas x 4 tentativas = 20 reqs"| Fatura["fatura-service:8080"]

    Sec --> Redis["RedisCacheFactory / Lettuce (Netty Off-Heap sem limite)"]
    Sec --> SSM["AWS SSM (SsmClient - ausente no classpath atual!)"]
```

---

## 3. Análise dos Dois Últimos Commits do `fatura-service` e Aplicabilidade

> **Nota de Escopo:** Embora o pedido tenha citado `caderneta-user-service` em um trecho, esta análise foi executada sobre o repositório ativo **`caderneta-dashboard-services`** (onde a atualização de `commons-utils` para `1.0.26112026171227` já foi aplicada localmente em `pom.xml`).

### 3.1. Commit `06cc8e05` (`skill + nova versao lib` — 26/11/2026)
* **O que mudou no `fatura-service`:** Adicionou skills de IA (`.agents/skills`, `AGENTS.md`, `CLAUDE.md`) e atualizou `commons-utils` para `1.0.26112026171227`.
* **Status no `caderneta-dashboard-services`:** **Já aplicado** (skills adicionadas no commit `aafe6e23` e `commons-utils:1.0.26112026171227` alterado localmente em `pom.xml`).

### 3.2. Commit `46c63f59` (`fix(fatura): isolar resumos e estabilizar banco, memoria e filas` — 26/11/2026)

Abaixo está o mapeamento completo de cada mudança feita no commit `46c63f59` do `fatura-service` e sua aplicabilidade ao `caderneta-dashboard-services`:

| Ajuste no `fatura-service` (`46c63f59`) | Aplicável ao `dashboard-services`? | Motivo / Adaptação Necessária |
|---|---|---|
| **Substituir `@EnableCache` por `RedisConfig.java`** | **SIM (OBRIGATÓRIO)** | Com `commons-utils:1.0.26112026171227`, `ehcache` virou `<optional>true</optional>`. `@EnableCache` importa `EhCacheFactory`, quebrando a inicialização. Criar `RedisConfig.java` importando apenas os beans Redis. |
| **Adicionar `org.reflections:reflections:0.10.2` e `software.amazon.awssdk:ssm` no `pom.xml`** | **SIM (OBRIGATÓRIO)** | `MultipleCacheConfig` referencia `org.reflections.Configuration` (falha já reproduzida no `mvn test`) e `SecurityAwsConfig` (`@EnableSecurity`) referencia `SsmClient`. *(Não é necessário adicionar `sns`, `secretsmanager` ou `dynamodb` pois `@EnableAws` não é usado no dashboard).* |
| **Excluir `io.jsonwebtoken:jjwt` (0.12.6) de `commons-security`** | **SIM (RECOMENDADO)** | `commons-security:1.0.25102026072710` puxa simultaneamente `jjwt:0.12.6` e `jjwt-api/impl/jackson:0.11.1`, causando risco de `NoSuchMethodError` em `Jwts.parserBuilder()`. |
| **Remover `@EnableScheduling` de `Application.java`** | **SIM (RECOMENDADO)** | `Application.java` (linha 18) declara `@EnableScheduling` sem nenhum método `@Scheduled` no projeto, criando pool de threads ocioso. |
| **Trocar imagem base do `Dockerfile` para JRE leve + timezone `America/Sao_Paulo`** | **SIM (OBRIGATÓRIO)** | Trocar `FROM --platform=$BUILDPLATFORM maven:3-amazoncorretto-21 AS build` para `FROM eclipse-temurin:21-jre-jammy` (ou `amazoncorretto:21-alpine`) com `tzdata` e `-Duser.timezone=America/Sao_Paulo`. |
| **Configurar `JAVA_TOOL_OPTIONS` com limites JVM/Netty + `memorySwap: "800m"` + tuning Elastic APM + `SWAGGER_ENABLED: "false"` em `infra/prod/config.json`** | **SIM (OBRIGATÓRIO)** | `infra/prod/config.json` do dashboard possui exatamente o mesmo problema (`800m`/`1G`, sem flags JVM, sem tuning APM, Swagger aberto em prod). |
| **Limitar threads do Tomcat em `application.yml` (`max: 30`, `min-spare: 5`, `max-connections: 100`) e condicionar `springdoc` a `${SWAGGER_ENABLED}`** | **SIM (OBRIGATÓRIO)** | O dashboard roda em Tomcat (via `commons-utils`), mantendo 200 threads default e Swagger ativo em produção. |
| **Fortalecer rotina de troca/rollback de container em `.github/workflows/execute-deploy.yml`** | **SIM (OBRIGATÓRIO)** | O `execute-deploy.yml` do dashboard ainda tem o bug de `docker ps -q` e ausência de limpeza prévia de `${APP_NAME}_old` / `$APP_NAME`. |
| **Remover `DatabaseConfig` / ativar `@EnableDatabase` (HikariCP)** | **NÃO** | `caderneta-dashboard-services` não acessa banco de dados relacional (é um BFF puramente HTTP + Redis). |
| **Ajustes JPA (`FetchType.LAZY`, `COUNT(*)`, `SerializationUtils.clone`, `IFaturaResumoRepository`)** | **NÃO** | Não há JPA/Hibernate nem entidades de banco no `caderneta-dashboard-services`. |
| **Ajustes SQS (`SqsConfig`, listeners, `QUEUE_SQS_ENABLED=false` no staging) e S3 (`S3CloudStorageProviderImpl`)** | **NÃO** | O `caderneta-dashboard-services` não consome filas SQS nem acessa S3. *(Porém, recomenda-se passar `-e ELASTIC_APM_ENABLED=false` no container de staging para reduzir pico de RAM no deploy).* |

---

## 4. Diagnóstico Detalhado de Problemas Encontrados

### 4.1. Problema 1 [BLOQUEANTE / P0] — Quebra de Inicialização após Atualização de `commons-utils:1.0.26112026171227`

* **Evidência Empírica (executada via `./mvnw test`):**
  ```text
  ApplicationTests.contextLoads » IllegalState Failed to load ApplicationContext
  BeanDefinitionStoreException: Failed to process import candidates for configuration class [com.caderneta.Application]:
  Failed to introspect Class [com.br.azevedo.infra.cache.MultipleCacheConfig]
  Caused by: java.lang.NoClassDefFoundError: org/reflections/Configuration
  Caused by: java.lang.ClassNotFoundException: org.reflections.Configuration
  ```
* **Causa Raiz:**
  1. Na versão `1.0.26112026171227` de `commons-utils`, as dependências `org.reflections:reflections`, `org.ehcache:ehcache`, `net.sf.ehcache:ehcache`, `software.amazon.awssdk:ssm` (além de `sns`, `secretsmanager`, `dynamodb` e `HikariCP`) foram marcadas como `<optional>true</optional>`.
  2. `Application.java` (linha 15) ainda usa `@EnableCache`, que importa `com.br.azevedo.infra.cache.ehCache.EhCacheFactory` (dependente de `ehcache`) e `MultipleCacheConfig` (dependente de `org.reflections`).
  3. `Application.java` (linha 17) usa `@EnableSecurity`, que importa `SecurityAwsConfig` (dependente de `software.amazon.awssdk:ssm`), mas `pom.xml` não declara `software.amazon.awssdk:ssm`.
  4. `pom.xml` (linhas 104–123) não exclui `io.jsonwebtoken:jjwt` (`0.12.6`) de `commons-security`, mantendo conflito de versão com `jjwt-api/impl/jackson:0.11.1`.

* **Solução:**
  1. Criar `src/main/java/com/caderneta/config/RedisConfig.java` (idêntico ao `fatura-service`) e **remover `@EnableCache`** de `Application.java`:
     ```java
     package com.caderneta.config;

     import com.br.azevedo.infra.cache.CacheProperties;
     import com.br.azevedo.infra.cache.MultipleCacheConfig;
     import com.br.azevedo.infra.cache.redis.RedisCacheFactory;
     import com.br.azevedo.infra.cache.redis.RedisProperties;
     import com.br.azevedo.infra.cache.redis.repository.impl.CacheRepositoryImpl;
     import org.springframework.context.annotation.Configuration;
     import org.springframework.context.annotation.Import;

     @Configuration(proxyBeanMethods = false)
     @Import({
             MultipleCacheConfig.class,
             RedisCacheFactory.class,
             CacheProperties.class,
             RedisProperties.class,
             CacheRepositoryImpl.class
     })
     class RedisConfig {
     }
     ```
  2. No `pom.xml`:
     * Declarar explicitamente `org.reflections:reflections:0.10.2` e `software.amazon.awssdk:ssm:2.21.12` (alinhado ao `awssdk.version` do `commons-utils`);
     * Adicionar `<exclusion>` para `io.jsonwebtoken:jjwt` dentro da dependência `commons-security`.

---

### 4.2. Problema 2 [CRÍTICO] — Consumo de Memória do Container (`800m` RAM / `1G` Swap), `Dockerfile` e Elastic APM

#### Anatomia do Orçamento de Memória Atual no Container (`dashboard-bff`)

| Componente de Memória | Estimativa Atual (sem tuning) | Origem no Projeto |
|---|---|---|
| **Java Heap** | ~200 MB – 320 MB | Default JVM (~25% RAM) + **triplicação de buffers em `WebClientConfig.logResponse()`** |
| **Metaspace (Classes)** | ~130 MB – 190 MB | Spring Boot 3.4 + Tomcat + WebFlux + Reactor Netty + Lettuce + Resilience4j + Springdoc + AWS SDK (S3/SQS/Netty transitivos de `commons-utils`) + **ByteBuddy do Elastic APM** |
| **CodeCache (JIT)** | ~50 MB – 85 MB | Compilação JIT + classes instrumentadas pelo Elastic APM |
| **Direct / Off-Heap Memory (Netty)** | ~100 MB – 250 MB+ | **Reactor Netty (`WebClient` sem `ConnectionProvider`, default 500 conexões) + Lettuce (Redis)** com `PooledByteBufAllocator` sem `-XX:MaxDirectMemorySize` |
| **Thread Stacks (Nativa)** | ~60 MB – 150 MB | Default `-Xss1m` × (Tomcat até 200 threads + Netty event loops + Lettuce I/O + Resilience4j + `@EnableScheduling` + Elastic APM + GC) |
| **Elastic APM Agent 1.50.0** | ~80 MB – 140 MB | `JAVA_TOOL_OPTIONS=-javaagent:/app/elastic-apm-agent.jar` com 100% de amostragem, stack traces irrestritos e captura padrão |
| **Total RSS Potencial** | **~620 MB – 1.135 MB** | **Ultrapassa `800m`, força Swap (`1G`), gera latência/GC pauses e risco de `OOMKilled (137)`** |

#### Causas Raiz na Infraestrutura e Container
1. **`Dockerfile` pesado e com bug de multi-arch (linhas 1–13):**
   * Usa `FROM --platform=$BUILDPLATFORM maven:3-amazoncorretto-21 AS build` como imagem final — embarca JDK completo + Maven (~500MB+), **não configura `tzdata` / `TZ=America/Sao_Paulo` / `-Duser.timezone=America/Sao_Paulo`**.
   * Como `release.yml` (linha 102) faz build `platforms: linux/amd64,linux/arm64`, o `--platform=$BUILDPLATFORM` sem segundo estágio faz a imagem `linux/arm64` conter binários `amd64`!
2. **`infra/prod/config.json` sem limites JVM/Netty e com Swap ativo (linhas 4–8 e 59–77):**
   * `"memory": "800m"`, `"memorySwap": "1G"` permite 200MB de swap em disco.
   * `JAVA_TOOL_OPTIONS` contém apenas `-javaagent:/app/elastic-apm-agent.jar`.
   * Faltam variáveis de tuning do Elastic APM e `SWAGGER_ENABLED: "false"`.
3. **`application.yml` sem limites do Tomcat e Swagger aberto (linhas 1–63):**
   * Ausência de `server.tomcat.threads.max` (default `200`).
   * Ausência de `springdoc.api-docs.enabled` / `springdoc.swagger-ui.enabled`.
   * **Segurança:** `cache.redis.config.password` (linha 56) possui senha hardcoded como valor default no `application.yml`.
4. **`infra/dev/config.json` incorreto:**
   * Contém configuração copiada do `fatura-services` (`nameAPP: "fatura-services"`, `port: "8081"`, `DATABASE_URL`, `HOST_QUEUE_SQS`).

#### Solução Recomendada (Infra / JVM / APM)
1. **Substituir o `Dockerfile`** por imagem JRE 21 enxuta (multi-arch nativa, sem `--platform=$BUILDPLATFORM`) com timezone configurado:
   ```dockerfile
   FROM eclipse-temurin:21-jre-jammy

   WORKDIR /app

   RUN test -r /usr/share/zoneinfo/America/Sao_Paulo \
       && ln -snf /usr/share/zoneinfo/America/Sao_Paulo /etc/localtime \
       && echo "America/Sao_Paulo" > /etc/timezone

   ENV TZ=America/Sao_Paulo
   ENV LANG=C.UTF-8

   ARG JAR_FILE=target/*.jar
   COPY ${JAR_FILE} app.jar

   ADD https://repo.maven.apache.org/maven2/co/elastic/apm/elastic-apm-agent/1.50.0/elastic-apm-agent-1.50.0.jar /app/elastic-apm-agent.jar
   RUN chmod 644 /app/elastic-apm-agent.jar

   ENTRYPOINT ["java", "-Duser.timezone=America/Sao_Paulo", "-jar", "/app/app.jar"]
   ```
2. **Atualizar `infra/prod/config.json`:**
   * Alterar `"memorySwap": "800m"` (desabilitar swap, igual ao `fatura-service`).
   * Definir `JAVA_TOOL_OPTIONS` (como o BFF não tem JPA/Hibernate nem SQS, `-Xmx256m` a `320m` é confortável dentro de `800m`):
     ```text
     -javaagent:/app/elastic-apm-agent.jar -Xms128m -Xmx288m -Xss512k -XX:MaxMetaspaceSize=176m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -XX:+UseSerialGC -Dio.netty.maxDirectMemory=67108864 -Dio.netty.allocator.numDirectArenas=1 -Dio.netty.allocator.numHeapArenas=1 -Dio.netty.allocator.maxOrder=8
     ```
   * Adicionar variáveis de tuning do Elastic APM e desabilitar Swagger:
     ```json
     { "name": "SWAGGER_ENABLED", "value": "false" },
     { "name": "ELASTIC_APM_TRANSACTION_SAMPLE_RATE", "value": "0.2" },
     { "name": "ELASTIC_APM_SPAN_STACK_TRACE_MIN_DURATION", "value": "50ms" },
     { "name": "ELASTIC_APM_CAPTURE_BODY", "value": "off" },
     { "name": "ELASTIC_APM_CAPTURE_HEADERS", "value": "false" },
     { "name": "ELASTIC_APM_METRICS_INTERVAL", "value": "60s" }
     ```
3. **Atualizar `application.yml`:**
   ```yaml
   server:
     port: ${PORT:8003}
     tomcat:
       threads:
         max: 30
         min-spare: 5
       max-connections: 100
       accept-count: 50

   springdoc:
     api-docs:
       enabled: ${SWAGGER_ENABLED:true}
     swagger-ui:
       enabled: ${SWAGGER_ENABLED:true}
       path: /swagger-ui.html
   ```
   E remover o default hardcoded de `REDIS_PASSWORD` (`password: ${REDIS_PASSWORD:}`).

---

### 4.3. Problema 3 [CRÍTICO] — Vazamento/Pressão de Memória e Instabilidade no `WebClientConfig`

* **Evidências (`src/main/java/com/caderneta/config/WebClientConfig.java`):**
  1. **`logResponse()` (linhas 82–102):**
     * Executa `clientResponse.bodyToMono(String.class)` em **todas as respostas** (mesmo `2xx`, onde o body nem sequer é logado!), carrega o JSON inteiro como `String` na Heap, recria um novo `ClientResponse.create(...).body(body).build()` (alocando novos buffers) e só então entrega para o Jackson desserializar.
     * **Consequências:** Triplica alocação de memória por chamada externa (5 chamadas paralelas em `/v1/dashboard/{email}/summary`), destrói o streaming do `Flux` em `/reports/{ano}` e provoca `DataBufferLimitException` se o payload exceder o limite padrão de `256 KB` do WebFlux.
  2. **`createHttpClient()` (linhas 65–72):**
     * Usa `TcpClient.create()` + `HttpClient.from(tcpClient)` (**API deprecada** no Reactor Netty).
     * Não define `ConnectionProvider` (usa default `maxConnections = 500`, sem `maxIdleTime`/`maxLifeTime`/`evictInBackground`), acumulando conexões ociosas e buffers off-heap do Netty.
     * Adiciona `new ReadTimeoutHandler(requestTimeout, TimeUnit.MILLISECONDS)` em `doOnConnected`: em pools de conexões keep-alive, esse handler permanece ativo enquanto a conexão está ociosa no pool, disparando `ReadTimeoutException` e fechando a conexão prematuramente (`PrematureCloseException`).

* **Solução:**
  1. Substituir `TcpClient` por `ConnectionProvider` dimensionado para container `1 vCPU / 800m` e `HttpClient.create(provider).responseTimeout(...)`:
     ```java
     private static HttpClient createHttpClient(String name, Integer requestTimeout, Integer connectionTimeout) {
         ConnectionProvider provider = ConnectionProvider.builder("pool-" + name)
                 .maxConnections(30)
                 .pendingAcquireMaxCount(60)
                 .pendingAcquireTimeout(Duration.ofSeconds(10))
                 .maxIdleTime(Duration.ofSeconds(30))
                 .maxLifeTime(Duration.ofMinutes(5))
                 .evictInBackground(Duration.ofSeconds(30))
                 .build();

         return HttpClient.create(provider)
                 .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectionTimeout)
                 .option(ChannelOption.SO_KEEPALIVE, true)
                 .responseTimeout(Duration.ofMillis(requestTimeout))
                 .compress(true);
     }
     ```
  2. Em `logResponse()`: **nunca ler o body em respostas `2xx`**! Apenas logar URI e status; ler o body somente se `!statusCode.is2xxSuccessful()` (ou delegar o log de erro para `.onStatus(HttpStatusCode::isError, ...)`).
  3. Configurar `ExchangeStrategies` com `maxInMemorySize` explícito (ex.: `2 * 1024 * 1024` = 2 MB) para evitar tanto `DataBufferLimitException` em relatórios anuais quanto crescimento descontrolado.

---

### 4.4. Problema 4 [ALTO] — Conflito de Dependências, Stack Híbrida (Tomcat + WebFlux) e Bibliotecas Ociosas

* **Evidências (`pom.xml`):**
  1. **Tomcat vs WebFlux:** `commons-utils` importa `spring-boot-starter-web` (Tomcat) e o `pom.xml` importa `spring-boot-starter-webflux` (Reactor Netty). O Spring Boot detecta Servlet e sobe **Tomcat**, usando `WebFlux` apenas como cliente (`WebClient`).
  2. **`springdoc-openapi-starter-webflux-ui:2.5.0` (linhas 85–89):**
     * Usa o starter **WebFlux** em um servidor que sobe como **Servlet/WebMVC** (causa endpoints do Swagger não funcionarem corretamente ou carregarem beans errados).
     * A versão `2.5.0` não é compatível com **Spring Boot `3.4.5`** (exige `2.8.x` para evitar `NoSuchMethodError` em `ControllerAdviceBean`).
     * Propriedade `<springdoc-openapi-ui.version>1.6.7</springdoc-openapi-ui.version>` (linha 24) é órfã/não utilizada.
  3. **Downgrade manual do Netty (`<netty.version>4.1.115.Final</netty.version>`, linha 25):**
     * Sobrescreve para trás a versão mais recente gerenciada pelo Spring Boot `3.4.5`, podendo reintroduzir bugs/CVEs já corrigidos.
  4. **Dependências não utilizadas inflando build/Metaspace:**
     * `mapstruct`, `lombok-mapstruct-binding` e `mapstruct-processor` — **0 ocorrências** no código-fonte.
     * `software.amazon.awssdk:s3`, `sqs` e `netty-nio-client` vêm transitivamente de `commons-utils` mesmo sem uso no BFF (avaliar `<exclusions>` cuidadosas ou tornar opcionais no `commons-utils` futuro).
  5. **Arquivos legados/órfãos na raiz:** `docker-entrypoint.sh` (`sleep 50`), `system.properties` (`java.runtime.version=11`) e `run_maven.sh` (caminho absoluto `/Users/siron/.m2/...`).

* **Solução:**
  * Trocar `springdoc-openapi-starter-webflux-ui:2.5.0` por `springdoc-openapi-starter-webmvc-ui:2.8.6` (compatível com Spring Boot 3.4.5 e Tomcat).
  * Remover `<netty.version>` e `<springdoc-openapi-ui.version>` do `pom.xml`.
  * Remover `mapstruct`, `lombok-mapstruct-binding` e `mapstruct-processor` do `pom.xml`.
  * Remover `docker-entrypoint.sh` e `system.properties` obsoletos; corrigir `infra/dev/config.json`.

---

### 4.5. Problema 5 [ALTO] — Bugs Funcionais, Falhas de Resiliência e Ineficiências no Código

1. **Circuit Breaker totalmente inativo (`ResilienceConfig.java` vs `FaturaClient.java` / `FaturaRecuperadaClient.java`):**
   * `ResilienceConfig` configura `ReactiveResilience4JCircuitBreakerFactory` e `CircuitBreakerRegistry` para `"fatura"` e `"fatura-recuperada"`, mas **nenhum dos clients chama `circuitBreaker.run(...)`**.
   * Quando o `fatura-service` degrada, cada requisição ao `/v1/dashboard/{email}/summary` dispara 5 chamadas paralelas × 4 tentativas (1 + 3 retries) = **20 chamadas HTTP**, agravando a sobrecarga do `fatura-service` e travando threads do Tomcat.
   * **Solução:** Injetar `ReactiveCircuitBreakerFactory` em `FaturaClient` e `FaturaRecuperadaClient` e envolver as chamadas com `circuitBreaker.run(mono, fallback)` (e aplicar o retry *antes* ou *dentro* da política de forma controlada, respeitando o `TimeLimiter`).
2. **Bug crítico de `Mono.zip` + `Mono.empty()` (`DashboardServiceImpl.java:54` e `FaturaRecuperadaClient.java:103`):**
   * Em `FaturaRecuperadaClient.getFaturasPorMes()`, o `.onErrorResume(...)` retorna `Mono.empty()`.
   * Em `DashboardServiceImpl.getDashboardSummary()`, `Mono.zip(resumoPorCategoria, evolucaoMensal, faturasAtuaisPendentes, categoriasFaturas, faturaByuser)` **cancela/completa vazio se qualquer `Mono` emitir vazio**, fazendo `.block()` retornar **`null`** (`HTTP 200 OK` com corpo vazio!).
   * **Solução:** Alterar o fallback de `getFaturasPorMes()` para retornar `Mono.just(new ProximasFaturasResponse(List.of(), ...))` (objeto vazio válido) em vez de `Mono.empty()`.
3. **`.block()` sem timeout (`DashboardServiceImpl.java:77` e `DashboardFaturaServiceImpl.java:58`):**
   * Bloqueia a thread do Tomcat indefinidamente se algum operador reativo não encerrar no tempo esperado.
   * **Solução:** Utilizar `.block(Duration.ofSeconds(15))` (ou migrar os controllers para retornarem `Mono<ResponseEntity<...>>` de ponta a ponta).
4. **Thread-hopping desnecessário em 1 vCPU e risco de `NPE` / `ArrayIndexOutOfBoundsException` (`DashboardFaturaServiceImpl.java`):**
   * `getReports()` (linhas 68–71): `.parallel().runOn(Schedulers.parallel()).map(this::enrichWithIconAndColor).sequential()` cria overhead de troca de contexto em 1 vCPU apenas para um `map` de CPU trivial. Substituir por `.map(this::enrichWithIconAndColor)`.
   * `getIconCategory()` (linha 128): `.stream().parallel()` usa o `ForkJoinPool.commonPool()` global para um simples lookup em memória. Substituir por `.stream()`.
   * `enrichWithIconAndColor()` (linha 184): `Math.abs(dto.getCategoria().hashCode()) % BACKGROUND_COLOR.size()` lança `NullPointerException` se `categoria == null` e pode gerar índice negativo se `hashCode() == Integer.MIN_VALUE`. Usar `Math.floorMod(Objects.toString(dto.getCategoria(), "").hashCode(), BACKGROUND_COLOR.size())`.
5. **Métodos órfãos, código duplicado e valores mockados:**
   * `getFilterRetry` e `isRetryableError` estão duplicados integralmente em `FaturaClient` e `FaturaRecuperadaClient` (extrair para classe utilitária/componente compartilhado).
   * `FaturaRecuperadaClient.getAnosFaturasRecuperadas()` não aplica `retryWhen` e, junto com `getGastosPorCategoria()`, não possui nenhum chamador na aplicação.
   * `DashboardServiceImpl` (linhas 110, 126, 140–148) possui `BigDecimal.valueOf(16000) //valor mocado`, percentuais fixos (`"+12%"`, `"+8%"`, `"-5%"`) e typos em mensagens (`"Comece agora a sua organizar sua vida financeira"`, `"Ralatorio de gastos"`).

---

## 5. Análise Comparativa do Fluxo de Deploy no GitHub Actions (`dashboard` vs `fatura-service`)

Foram comparados todos os 6 arquivos de workflow em `.github/workflows/`:

| Workflow | Status vs `fatura-service` | Observações |
|---|---|---|
| `deployment-ci.yml` | **Igual** | Apenas JDK 21 vs JDK 17 (correto). Usa `actions/cache@v3` (recomenda-se atualizar para `v4` em ambos). |
| `workflow-develop.yml` | **Igual** | Apenas JDK 21 vs JDK 17 (correto). Fluxo `develop -> release/1.0.X` idêntico. |
| `release.yml` | **Igual** | Apenas JDK 21 vs JDK 17 (correto). **Atenção:** faz build `linux/amd64,linux/arm64`, que hoje está quebrado pelo `--platform=$BUILDPLATFORM` no `Dockerfile` do dashboard! |
| `workflow-main.yml` | **Igual** | Idêntico linha por linha. |
| `rollback-deploy.yml` | **Igual** | Idêntico linha por linha. |
| **`execute-deploy.yml`** | **DIVERGENTE (COM BUGS)** | **Possui 4 diferenças críticas na rotina de deploy na VPS (ver tabela abaixo).** |

### Divergências Críticas em `.github/workflows/execute-deploy.yml`

| Ponto | `caderneta-dashboard-services` (Atual) | `fatura-service` (Referência) | Risco / Ação |
|---|---|---|---|
| **1. Limpeza prévia de `${APP_NAME}_old`** | **Ausente** (linhas 263–267) | `docker rm -f "${APP_NAME}_old" 2>/dev/null \|\| true` (linha 270) | **ALTO:** Se houver backup residual de um deploy anterior, `docker rename` falha e o `docker run` quebra por nome já em uso. **Alinhar ao `fatura-service`.** |
| **2. Detecção do container atual** | `docker ps -q -f name=^/${APP_NAME}$` (linha 264) | `docker ps -a -q -f name=^/${APP_NAME}$` (linha 272) | **ALTO:** `docker ps -q` ignora containers parados/crashados. Se `dashboard-bff` estiver `Exited`, o deploy falha com erro de conflito de nome. **Alinhar ao `fatura-service`.** |
| **3. Salvaguarda antes do `docker run` e rollback** | Sem `docker rm -f "$APP_NAME"` antes do `run`; usa `docker rm "$APP_NAME"` no rollback (linha 309) | `docker rename ... \|\| docker rm -f "$APP_NAME"` + `docker rm -f "$APP_NAME"` antes do `run` e no rollback (linhas 275–279, 321) | **ALTO:** Garante nome livre antes de subir produção e remoção forçada no rollback. **Alinhar ao `fatura-service`.** |
| **4. Extração da versão do `pom.xml`** | `mvn help:evaluate ... \|\| python3 -c ...` (linha 83) | `mvn help:evaluate ... \| grep -oE ...` + fallback `grep/sed` (linhas 83–86) | **BAIXO:** Alinhar para manter padronização (evita falha caso `mvn` emita warnings no stdout antes da versão). |
| **5. Porta de staging e APM no staging** | `TEST_PORT=18000` (linha 221) | `TEST_PORT=9050` + `-e QUEUE_SQS_ENABLED=false` (linhas 224, 238) | **BOM MANTER PORTA DISTINTA (`18000`)** para evitar colisão se os dois serviços fizerem deploy simultâneo. **Melhoria:** adicionar `-e ELASTIC_APM_ENABLED=false` no `docker run` do container `_staging` para reduzir o pico de RAM na VPS durante o Zero Downtime. |

---

## 6. Plano de Ação Priorizado (Roadmap)

### Fase 1 — P0: Desbloqueio de Startup, Estabilidade de Memória e Deploy (Imediato)
| # | Ação | Arquivo / Escopo | Impacto Esperado |
|---|---|---|---|
| 1 | Criar `RedisConfig.java`, remover `@EnableCache` e `@EnableScheduling` de `Application.java` | `Application.java`, `RedisConfig.java` | Resolve `NoClassDefFoundError` e elimina threads ociosas |
| 2 | Adicionar `org.reflections:reflections:0.10.2` e `software.amazon.awssdk:ssm:2.21.12`; excluir `io.jsonwebtoken:jjwt` de `commons-security` | `pom.xml` | Restaura `mvn test` (`ApplicationTests.contextLoads()`) e elimina conflito JJWT |
| 3 | Substituir `Dockerfile` por `eclipse-temurin:21-jre-jammy` com `tzdata` e `-Duser.timezone=America/Sao_Paulo` (removendo `--platform=$BUILDPLATFORM`) | `Dockerfile` | Reduz imagem (~500MB → ~200MB), corrige build ARM64 e timezone |
| 4 | Aplicar limites JVM/Netty em `JAVA_TOOL_OPTIONS`, `memorySwap: "800m"`, tuning do Elastic APM e `SWAGGER_ENABLED: "false"` | `infra/prod/config.json` | Contém RSS dentro de `800m` com 0 swap e evita `OOMKilled` |
| 5 | Limitar Tomcat (`max: 30`, `min-spare: 5`, `max-connections: 100`), condicionar Swagger a `${SWAGGER_ENABLED}` e remover senha Redis hardcoded | `application.yml` | Reduz memória nativa de threads e corrige exposição de credencial/Swagger |
| 6 | Alinhar `.github/workflows/execute-deploy.yml` ao `fatura-service` (`docker ps -a`, limpeza de `_old`, `docker rm -f`, `-e ELASTIC_APM_ENABLED=false` no staging) | `.github/workflows/execute-deploy.yml` | Elimina falhas de deploy por conflito de container e reduz pico de RAM |

### Fase 2 — P1: Correções Estruturais de Memória, Resiliência e Bugs na Aplicação
| # | Ação | Arquivo / Escopo | Impacto Esperado |
|---|---|---|---|
| 7 | Corrigir `WebClientConfig`: remover buffering de body `2xx` em `logResponse()`, migrar de `TcpClient` para `HttpClient.create(ConnectionProvider)` com `responseTimeout`, `maxConnections=30` e `evictInBackground` | `WebClientConfig.java` | Reduz alocação de Heap em ~66% por chamada, restaura streaming e elimina `PrematureCloseException` |
| 8 | Ativar o `ReactiveCircuitBreakerFactory` configurado em `ResilienceConfig` dentro de `FaturaClient` e `FaturaRecuperadaClient` e extrair lógica duplicada de retry | `FaturaClient.java`, `FaturaRecuperadaClient.java` | Protege `dashboard-bff` e `fatura-service` contra tempestade de retries |
| 9 | Corrigir fallback de `getFaturasPorMes()` (evitar `Mono.empty()` no `Mono.zip`), adicionar timeout no `.block(Duration.ofSeconds(15))`, remover `.parallel()` em 1 vCPU e usar `Math.floorMod` em `enrichWithIconAndColor` | `FaturaRecuperadaClient.java`, `DashboardServiceImpl.java`, `DashboardFaturaServiceImpl.java` | Elimina respostas `null` silenciosas, bloqueios indefinidos e riscos de `NPE`/índice negativo |
| 10 | Trocar `springdoc-openapi-starter-webflux-ui:2.5.0` por `springdoc-openapi-starter-webmvc-ui:2.8.6`, remover `<netty.version>`, `mapstruct` e arquivos legados (`docker-entrypoint.sh`, `system.properties`) | `pom.xml`, raiz do projeto, `infra/dev/config.json` | Compatibilidade total com Spring Boot 3.4.5, menos classes no Metaspace e repositório limpo |

### Fase 3 — P2: Evolução e Padronização
| # | Ação | Arquivo / Escopo | Impacto Esperado |
|---|---|---|---|
| 11 | Adicionar testes unitários cobrindo `WebClientConfig`, fallback do `Mono.zip` (quando `getFaturasPorMes` falha), `CircuitBreaker` e `enrichWithIconAndColor` com categoria nula | `src/test/...` | Garante regressão zero nos fluxos críticos |
| 12 | Avaliar atualização de `actions/cache@v3` → `v4` em todos os workflows e remover valores mockados (`16000`, `"+12%"`) em `DashboardServiceImpl` quando os endpoints reais estiverem prontos | `.github/workflows/*`, `DashboardServiceImpl.java` | CI mais estável e dados 100% reais no dashboard |

---

## 7. Runbook de Diagnóstico na VPS (Antes e Depois das Correções)

```bash
# 1. Consumo atual de RAM, CPU e PIDs do dashboard-bff
docker stats --no-stream dashboard-bff

# 2. Verificar OOMKills e restarts
docker inspect dashboard-bff --format='OOMKilled={{.State.OOMKilled}} ExitCode={{.State.ExitCode}} RestartCount={{.RestartCount}}'

# 3. Quantidade de threads ativas na JVM
docker exec dashboard-bff jcmd 1 Thread.print | grep -E '^"' | wc -l

# 4. Distribuição de Heap e Metaspace
docker exec dashboard-bff jcmd 1 GC.heap_info

# 5. Conferir logs de erro de timeout / PrematureClose / DataBufferLimitException
docker logs dashboard-bff --since 24h 2>&1 | grep -iE "OutOfMemory|PrematureClose|ReadTimeout|DataBufferLimit|ClassNotFound|NoClassDef" | head -n 50
```

---

## 8. Critérios de Aceite e Métricas de Sucesso (KPIs)

| Métrica | Estado Atual | Meta Pós-Correção | Forma de Medição |
|---|---|---|---|
| **Build & Testes (`./mvnw test`)** | **Falha** (`NoClassDefFoundError: org/reflections/Configuration`) | **100% verde** (`ApplicationTests` + unitários) | GitHub Actions / `./mvnw test` |
| **Consumo RSS do Container (`docker stats`)** | Próximo ou acima de `800m` (com swap) | Estável entre **280 MB – 480 MB** após 24h | `docker stats` / Elastic APM |
| **Uso de Swap do Container** | Até `200m` (`memorySwap: 1G`) | **0 MB** (`memory == memorySwap == 800m`) | `docker stats` / cgroup |
| **OOMKill / Restarts inesperados** | Risco contínuo sob carga | **0 OOMKills** em 7 dias consecutivos | `docker inspect` |
| **Threads Ativas na JVM** | > 60–100+ threads sem teto | Estável em **<= 45 threads** | `jcmd 1 Thread.print` |
| **Alocação por Chamada `WebClient`** | Buffering 3x do body em 100% das respostas | Zero buffering em `2xx` + streaming preservado | Profiler / Elastic APM |
| **Deploy Zero Downtime (`execute-deploy.yml`)** | Risco de falha por conflito de container parado/`_old` | **100% idempotente** (alinhado ao `fatura-service`) | GitHub Actions |
