# REVIEW-001 — Modo autônomo de Revisão

Base: 0f16a7cb22ef50e868c58edfb451e3dbcb39834e (PR80 integrado; ARCH 46716690257, sete jobs aplicáveis aprovados). Decisão da mantenedora: Revisão é modo de estudo próprio, com banco expansível, sessões personalizadas e recomendadas; compartilha motor com revisões opcionais da trilha, não comanda a progressão de aulas. Biblioteca, Multidisciplinas e Laboratórios permanecem destinos independentes.

## Fonte e fronteira de integração

Consultados na Library os documentos docs/editorial/banco-revisao.md, distribuicao-revisoes.md, lote-001.json e scripts/validate_review_bank.py. Banco editorial inicial: 149 atividades (24 quizzes, 125 textos, 57 integradoras), cinco lotes, ainda fora do manifesto de runtime. Não copiar para o APK, buscar docs não assinados, alterar a Library neste ramo ou criar exercícios práticos no lugar da mantenedora. Publicação autenticada deverá vincular índice de revisão, tamanho, SHA-256 e bytes ao snapshot, com versão explícita e validação estrita; acordo com frente editorial antes de implementação. Sem fallback não autenticado.

## REVIEW-001.1 — domínio inicial

ReviewSession.Activity representa metadados de seleção, IDs rev-* separados das aulas, módulos requeridos não vazios, disciplinas/foco, família, dificuldade 1–3 e modalidade. Formatos SINGLE_CHOICE, MULTIPLE_CHOICE, TRUE_FALSE, TEXT, CODE; quiz editorial v1 equivale a SINGLE_CHOICE, text a TEXT. Outros formatos não são aceitos implicitamente por futuro parser v1. CODE requer capacidade explícita PORTUGOL_STUDIO, JAVA8, JAVA8_SWING ou PYTHON. Java convencional não implica Swing; capacidade vazia por padrão; nenhuma execução, chamada IPC, negociação real ou motor ativado por este contrato.

RECOVERY exige todos os módulos requeridos presentes no catálogo autenticado e no conjunto explícito de conhecidos. DIAGNOSTIC dispensa apenas conhecimento prévio, nunca presença no catálogo ou capacidade de execução. Não inferir aulas intermediárias por posição. A UI futura deve distinguir diagnóstico e recuperação. Filtro por disciplina primária (não qualquer disciplina associada), formato e limite de 1–50; padrão seis. Ordenação determinística por ID, diversidade por família inédita, depois menor representação de formato, depois disciplina primária, e ID para desempate. Sem repetir ID; rejeita banco com IDs duplicados. Pode repetir família se não há alternativa; retorna menos atividades se faltarem elegíveis, sem preencher artificialmente. Não é algoritmo adaptativo, não considera histórico, tempo, dificuldade como filtro, objetivo granular ou proporções editoriais por etapa ainda. A entrada do domínio não autentica a origem nem valida consistência disciplinas/módulos; responsabilidade do futuro adaptador estrito. Não persiste respostas, não declara domínio nem conclusão de aulas.

## Próximos incrementos

1. Contrato de publicação e decodificação versionado, independente de aulas e bancos editoriais; acordar com Library e validar fixtures assinadas e negativas, sem mexer em confiança criptográfica fora do contrato.
2. Interface autônoma com seleção de disciplinas, assuntos, formatos, tamanho e diagnóstico explícito; sessões e respostas locais com IDs próprios e política de backup/migração antes de dados reais. Questões discursivas com critérios e autoavaliação, sem nota automática fictícia. Feedback, pistas e gabarito sob demanda.
3. Capacidades de código somente após LANG-001–004 e validação de isolamento, sem executar código no leitor, sem simular resultados. Incluir construção, depuração e rastreamento; simulados e desafios mais extensos podem ter contratos próprios.
4. REVIEW-002: histórico, erros, variedade, recuperação espaçada e sugestões ajustáveis; não exigir calendário ou concluir todas as atividades.
5. REVIEW-003: sessões opcionais após aula (1–3), bloco (3–5), etapa (6–8), percurso (8–12), conforme recomendação editorial, sem bloquear avanço. Conhecimento prévio explícito e leitura/conclusão precisam de política clara, não inferir domínio por resposta.

## Aceite e reversão

Testes sintéticos ReviewSessionCheck chamados dentro do gate de instrumentação ProgressBackupCheck existente: elegibilidade integral, ausência de módulos, revisão vazia, diagnóstico, ordem determinística e variedade, filtros, limites, duplicatas e capacidades independentes. Sem alteração de produção fora do novo domínio ainda não conectado. Novos arquivos fora da allowlist de escopo; matriz completa esperada. CI pendente. Reversão por revert sem migração. Library e Cryptotheca intactas.
