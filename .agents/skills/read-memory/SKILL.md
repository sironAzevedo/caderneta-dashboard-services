---
name: read-memory
description: Carrega e mantém atualizada a memória arquitetural do caderneta-dashboard-services (memory.md). DEVE ser executada por qualquer agente de IA ANTES de iniciar qualquer alteração e DEPOIS de concluir mudanças relevantes.
---

# Skill: Leitura e Atualização Obrigatória da Memória (`read-memory`)

## Antes de qualquer alteração
1. Leia integralmente [`memory.md`](../../../memory.md) na raiz do repositório.
2. Verifique as integrações downstream (`fatura`, `fatura-recuperada`, `receita`), regras de resiliência (fallback sem quebrar o Dashboard) e controles de segurança em [`docs/SECURITY_TESTS.md`](../../../docs/SECURITY_TESTS.md).

## Depois de qualquer alteração
3. **Atualize [`memory.md`](../../../memory.md)** sempre que adicionar/alterar endpoints, clientes downstream, variáveis de ambiente, regras de cálculo do Dashboard ou controles de segurança.
4. Execute `./mvnw test` antes de finalizar.
