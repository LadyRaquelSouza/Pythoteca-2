# Diário de desenvolvimento

Memória operacional versionada da Pythoteca. Diferente do diário pedagógico Pythoteca por dentro, este registro permite retomar o trabalho sem depender de conversas anteriores.

## Protocolo obrigatório de continuidade

Antes de iniciar uma etapa: ler STATUS.md, ADRs, modelo de ameaças e PRs abertos; conferir main e CI reais. Registrar objetivo, hipótese, alternativas, escopo aprovado, critérios de aceite e plano de reversão. Não tratar propostas como decisões.

Durante: registrar mudanças, commits, experimentos, resultados negativos, hipóteses descartadas, decisões e desvios. Atualizar STATUS.md em cada ponto de parada, inclusive antes de aguardar CI. Não registrar segredos, dados pessoais ou materiais privados.

Depois: registrar evidências, commit testado, execução e tentativa, artefatos, limitações, decisão de merge e próximo passo. Não apagar falhas anteriores. Corrigir afirmações antigas com notas explícitas. Distinguir planejado, aprovado, implementado, testado, bloqueado e concluído.

Cada PR deve incluir atualização do diário ou justificar por que não precisa. Registros devem permanecer no repositório; a Library recebe explicações pedagógicas, não substitui a memória operacional.

## Índice

- [Estado atual e retomada](STATUS.md)
- [Histórico reconstruído até ARCH-002e2](history-001.md)
- [Plano ARCH-002e3](ARCH-002e3.md)
- [ARCH-002e3.1: Wrapper versionado](ARCH-002e3.1.md)
- [Modelo de registro](TEMPLATE.md)

A reconstrução inicial é retrospectiva e não equivale a uma auditoria integral de todas as conversas ou logs.

## Ciclo de retomada aprovado pela mantenedora

Na mesma sessão, verificar CI e head exato, registrar resultados, integrar PR aprovado e implementar o próximo incremento coerente até abrir novo PR ou encontrar bloqueio real. Não exigir novo comando de continuação entre merge e implementação. Preservar critérios de segurança e decisões que exigem aprovação. Não prometer trabalho fora da sessão.
