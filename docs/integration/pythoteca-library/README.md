# Pendências de integração provenientes da Pythoteca-Library

Registro de encaminhamento editorial — 02/12/2026. Origem: Pythoteca-Library, main efca6fbeada070a505247e23979163a183cc95f1, consolidação da carteira principal (PR 97). Base observada deste repositório: 46185a72ca13ec3f4d955f2e6adca69a6b7bf157. Este documento contém propostas para avaliação na frente responsável pelo aplicativo, não autorização para alterar arquitetura, fechar marcos ou interromper trabalhos atuais.

A Library possui 45 aulas no catálogo v2 e, separadamente, 14 Multidisciplinas, 84 unidades, 670 capítulos, 979 atividades numeradas e 14 projetos integradores consolidados editorialmente. Banco transversal editorial: 149 atividades na referência de STUDY-001/REVIEW-001; recontar no snapshot escolhido antes de fixar oráculo. Os acervos complementares não estão distribuídos pelo manifesto atual. O percurso de 45 aulas/7 etapas é inicialmente empacotado no aplicativo. Os números não são limites de capacidade.

## Como utilizar este registro

Cada identificador LIB-INT é uma demanda de interface entre projetos, não um novo marco oficial. Estados iniciais: proposta, aguardando análise do responsável, salvo evidências experimentais explicitamente indicadas. Relacionar PRs, testes, revisões e decisão de aceitação aqui ou no documento de desenvolvimento responsável; preservar histórico. Não marcar concluído apenas por existir uma especificação. Não substituir STUDY-001, TRAIL-001, REVIEW-001, MULTI-001, LANG-001–004, DATA-001, CATALOG-001, ARCH-002 ou DISTRIBUTION-001.

## LIB-INT-01 — Contrato versionado de publicação de múltiplos acervos (prioridade alta; bloqueador de distribuição complementar)

Evidência: CATALOG-V2, CATALOG-PUBLISH, STUDY-001 e REVIEW-001. PYTHCAT2 autentica o índice de modules; não autentica por si só banco transversal, percurso ou Multidisciplinas. A expansão já é prevista em STUDY-001; não criar implementação concorrente.

Proposta: definir com Library e Cryptotheca um contrato comum de snapshot autenticado que cubra índices, metadados e bytes de cada arquivo necessário. Avaliar extensão versionada com novo envelope/magic versus outra composição explicitamente autenticada; não escolher formato definitivo neste registro. Vincular tipo de acervo, versão de esquema, identidade estável, caminho permitido, tamanho, digest, referências e revisão/geração conforme contrato. Preservar separação entre origem autenticada e validade semântica; limites de memória/volume por acervo e globais, ausência de duplicatas, caminhos restritos, parsing estrito, referências íntegras e DAG de dependências. Considerar acervos opcionais e expansão futura sem lista curricular hardcoded. Não interpretar conteúdo desconhecido ou não autenticado, nem realizar downgrade silencioso.

Aceite proposto: especificação compartilhada com bytes exatos de assinatura, fixtures positivas e negativas consumidas pelos três projetos, rejeição de adulteração, acervo omitido/substituído, referência quebrada, ciclo, duplicata, tamanho/versão desconhecidos e rollback; migração/reversão explícitas e política para leitores antigos. Preservar testes v2 existentes. Nenhuma alteração de produção antes dos gates vigentes. Dependências: LIB-INT-02/03 (contrato semântico), Cryptotheca LIB-INT-01/07.

## LIB-INT-02 — Multidisciplinas como modo autônomo (alta)

Evidência: STUDY-001 já prevê MULTI-001, identidade e progresso próprios; sua descrição editorial inicial está desatualizada. A Library concluiu as 14 trilhas.

Proposta: atualizar referência editorial, acordar representação de trilhas/unidades/capítulos, objetivos, bases acadêmicas, dependências internas por unidade, ordem recomendada, exemplos, atividades com pistas/soluções, projetos em entregas, rubricas e critérios de evidência. IDs estáveis separados de aulas e banco transversal, referências explícitas e versionamento de conteúdo. Não deduzir ordem alfabética: Do bit à imagem recomenda A,B,C,E,D,F; E não depende de D. Manter consulta livre e conhecimento equivalente, sem bloquear percurso principal, sem tornar todas as atividades obrigatórias, sem duplicar progresso de disciplinas. Diferenciar atividades escritas, práticas opcionais e capacidades de execução; texto inerte, código somente sob ação explícita. Não carregar Markdown arbitrário ou HTML ativo da rede.

Aceite: contrato e piloto Do bit à imagem preservando conteúdo, dependências, alternativas e quatro entregas; leitura, navegação, atividades, retomada, progresso próprio e ausência de execução automática; testes com acervo ausente/incompatível e referências inválidas. Só converter as demais 13 trilhas após homologar piloto e regras de fidelidade. Dependências: LIB-INT-01/04; LIB-INT-05 somente para práticas executáveis.

## LIB-INT-03 — Banco transversal e percurso distribuídos (alta)

Evidência: REVIEW-001 já implementa domínio, parser experimental, controlador e persistência de sessões; TRAIL-001 usa sequência inicial empacotada. Não substituir essas frentes.

Proposta: autenticar índice/lotes do banco e plano de percurso por LIB-INT-01; manter IDs rev-* e IDs de aulas separados; preservar quiz/text atuais, respostas abertas sem autocorreção inventada, elegibilidade por módulos conhecidos, diagnóstico explícito, revisão opcional, sessões personalizadas e recomendadas, compartilhamento do motor de revisão e não bloqueio de estudo. Versionar revisão/publicação no checkpoint; definir continuidade de sessões quando gabarito ou conteúdo muda, sem reinterpretar resposta antiga sob conteúdo novo. Atualizar plano remoto somente autenticado, mantendo progresso por ID e consulta livre.

Aceite: snapshot real do banco conferido, plano de 45 aulas/7 etapas confrontado com fonte editorial atual, fixtures assinadas, dependências/IDs/capacidades inválidos rejeitados, retomada de sessão com conteúdo compatível e política explícita de incompatibilidade, sessão concluída preservada. Não habilitar fallback unsigned nem forçar migração automática.

## LIB-INT-04 — Identidade, progresso, migração e backup (alta para integração)

Proposta: contrato de IDs permanentes por acervo e versão/revisão de conteúdo; progresso de aula compartilhado entre biblioteca e percurso, revisão com identidade de sessão própria, Multidisciplinas com identidade/progresso próprios. Definir conclusão, conhecimento equivalente, atualização de exercícios, retirada de conteúdo e referências antigas. Preservar rascunhos e histórico; não apagar nem reatribuir silenciosamente IDs. Estender backup/migração somente após consolidar contrato e armazenamento dos modos. O backup de progresso existente é em claro e usa digest não autenticado; cifragem autenticada é extensão separada (LIB-INT-08), não pré-condição para leitura teórica.

Aceite: casos de revisão de conteúdo, inclusão/reordenação/retirada de unidade, sessão aberta durante atualização, progresso compartilhado sem duplicação, migração/rejeição de versões incompatíveis, restauração não destrutiva e aviso de privacidade. Confrontar STUDY-001, REVIEW-001 e DATA-001; não substituir stores existentes sem evidência.

## LIB-INT-05 — Matriz de capacidades e revisão Java/Swing (alta; bloqueador apenas de práticas dependentes)

Java 8 é referência curricular obrigatória. A Library já usa compilação alvo 8 em JDK moderno para exemplos headless; isso não prova JVM 8 real nem Swing no Android. Preservar LANG-001–004 e o isolamento reader/executor. Definir matriz por linguagem, API, entrada/saída, classes, arquivos, bibliotecas, limites, Swing (componentes, layouts, eventos, diálogos, foco, estado, EDT) e modalidade de exercício. Distinguir Java/Swing convencional e variante pedagógica compatível, com divergências documentadas. Não modificar exemplo acadêmico correto para mascarar limitação do runtime. Python e Portugol também exigem capacidades explícitas, licenças e isolamento homologados.

Aceite: referência real JDK/JVM 8 para exemplos convencionais em ambiente autorizado; testes no executor efetivo por capacidade e resultados/diagnósticos comparáveis; exercício sem capacidade disponível continua legível e não executável, com motivo; revisão conjunta de aulas, exemplos, Multidisciplinas e exercícios futuros. Não criar exercícios acadêmicos de Portugol/Java no lugar da mantenedora. Leitura, relatórios e atividades escritas não dependem da conclusão desta frente.

## LIB-INT-06 — Homologação de conteúdo real e experiência de estudo (alta após piloto)

Proposta: corpus de testes fixado por revisão da Library, incluindo 45 módulos atuais, banco, percurso e piloto, depois 84 unidades. Testar renderização de textos longos, código, tabelas, diagramas representados, Unicode, pistas, respostas, projetos e rubricas sem truncamento; acessibilidade, escala de texto, consumo de memória, erro/retry, download sob demanda e leitura offline opcional. Preservar preferência de uso conectado. Não transferir apostilas privadas ou material não revisado.

Aceite: inventário comparado à fonte, testes de fidelidade campo a campo e navegação instrumentada, regressões v2, limites justificados, testes físicos conforme ARCH/DISTRIBUTION/VALIDATION, inclusive Moto G05 quando autorizado. CI sintético não equivale a homologação física. Não publicar automaticamente.

## LIB-INT-07 — Integração criptográfica e publicação experimental conjunta (alta)

A Cryptotheca já dispõe de assinatura de catálogo e testes conjuntos descartáveis; a Pythoteca possui publicador/verificador e integração experimental de trust bundle. Preservar separação entre identidade editorial e APK; chave privada, senha e recuperação fora de CI/Git/app. Consumidor verifica publicamente cadeia completa, incluindo piso/geração, âncora confiável, transição/revogação e cache. Não assumir que hash sozinho autentica origem, nem que assinatura prova correção pedagógica. Coordenar alteração de validador fixado na Cryptotheca quando mudar contrato.

Aceite: staging de revisão fixa, assinatura local descartável, verificação independente pelo consumidor, alteração de aula/índice/manifesto rejeitada, assinatura incorreta, ausência de âncora, replay/rollback, rotação e falhas de cache; nenhuma chave real antes de aprovação de produção. Manter fluxo APK-001/CRYPTO-THECA-HANDOFF independente, testes de instalação/IPC dos APKs efetivamente assinados, gates de produção e recuperação. Não introduzir Cryptotheca como dependência Android obrigatória.

## LIB-INT-08 — Confidencialidade de backups e exportações (posterior, não bloqueia catálogo)

Avaliar contrato interoperável de cifragem autenticada quando houver necessidade demonstrada. Chave/finalidade separadas de assinatura editorial e APK; formato versionado, KDF/perfil revisado, recuperação, limites, rejeição de adulteração, compatibilidade de importação e ausência de perda silenciosa. Android poderá implementar consumidor de contrato padrão sem exigir CLI da Cryptotheca. Não projetar algoritmo próprio, não cifrar aulas públicas sem motivo, não reutilizar identidade de assinatura. Aceite futuro: análise de ameaças, testes de interoperabilidade/recuperação, avisos de dados em claro e aprovação explícita.

## Ordem sugerida e limites

Concluir incrementos independentes de REVIEW e APK já em curso; em paralelo acordar LIB-INT-01–04 com Library, desenhar piloto sem publicar. Homologar piloto e validação conjunta descartável (06/07), expandir acervo após aceite, integrar práticas por capacidade (05), avaliar 08 depois. Esta ordem é sugestão, não substitui prioridades da mantenedora. Sem mudanças de código, manifesto, segurança, chaves, runtime ou dados neste encaminhamento. A revisão de origem examinou documentos e estado de PR/CI, não auditou integralmente código ou segurança.

## Referências públicas

- [Consolidação editorial da Library](https://github.com/LadyRaquelSouza/Pythoteca-Library/blob/main/docs/editorial/multidisciplinas-consolidacao.md)
- [STUDY-001](../../development/STUDY-001.md), [REVIEW-001](../../development/REVIEW-001.md), [CATALOG-V2](../../development/CATALOG-V2.md), [CATALOG-CRYPTO-THECA](../../development/CATALOG-CRYPTO-THECA.md), [LANG-001](../../development/LANG-001.md), [handoff APK](../../CRYPTO-THECA-HANDOFF.md).
- A frente Cryptotheca mantém seu próprio registro de encaminhamento, em repositório separado. Não reproduzir material privado ou segredos neste documento público.

## Complemento: confrontação técnica do modelo semântico 0.1

03/12/2026. Origem: [modelo semântico 0.1 da Library](https://github.com/LadyRaquelSouza/Pythoteca-Library/blob/ab3d065a1148b951877b6bcde8778122092cf500/docs/editorial/multidisciplinas-modelo-semantico.md), PR 102 incorporado após CI duplo. Base técnica examinada: 88914de2a46f6fae7cb6ff34a5cf01d6dfa4c32d. Proposta para revisão, não aprovação de implementação.

| Componente observado | Diferença em relação ao modelo | Encaminhamento |
|---|---|---|
| CatalogMetadata / CatalogJson | schema 2, chaves fechadas, IDs aula[0-9]{2,8}, caminho derivado modules/ | preservar parser v2; definir índice tipado multiacervo e decodificador separado, sem ampliar regex/allowlist indiscriminadamente |
| CatalogTrust / CatalogPublisher | PYTHCAT2, 60 bytes, RSA3072, digest do único índice; preparação e verificação específicas | novo contrato explícito, versão/finalidade vinculadas, compatibilidade e ativação coerente; não interpretar extensão como v2 |
| StudyLesson / LessonParser | capítulos e exercícios quiz/text de aula, parser limitado | domínio imutável de trilha/unidade/capítulo/projeto/entrega/critério, decoder fechado; reutilizar primitivas de parsing somente após revisão dos limites |
| ReviewBank | lotes e atividades com IDs próprios e metadados esperados; não autentica publicação | conservar motor e identidade da revisão, integrar apenas por contrato autenticado; não tratar projeto como lote de exercícios |
| StudyProgress / ProgressBackup | store v1 com pares aula/exercício, posição de capítulo, histórico e backup delimitado | namespace e store/migração próprios de Multi, posições de tela distintas de IDs; manter restore e histórico existentes; avaliar revisão de conteúdo e backup versionado |

### Decisões solicitadas (LIB-INT-01/02/04/05/06)

- A1: escolher representação de blocos inertes, tabelas, listas e código com whitespace; links externos só por ação explícita; visibilidade de pistas/soluções definida por papel, não pelo tipo.
- A2: acordar identidade estável por entidade, registro de aliases/tombstones, revisão de conteúdo e mapeamento explícito de migração; preservar rascunhos e histórico; sem remapeamento por posição ou título.
- A3: separar leitura, progresso, autoavaliação qualitativa, critérios textuais e rubricas pontuadas; entregar referência por segmento de capítulo, sem duplicar entrega 3 quando em duas seções. Não inventar nota automática.
- A4: acordar limites defensivos por tipo e totais; medidas de corpus não são limites Android. Rejeitar chaves duplicadas, versão/tipo desconhecido, IDs duplicados, referências quebradas, ciclos, overflow e caminhos inválidos. Testar aquisição, cache e atualização sem mistura de revisões; não substituir catálogo ativo por candidato incompleto.
- A5: confirmar integração com modos de estudo e matriz de capacidades; consulta livre, percurso principal e revisão preservados; Multi independente. Java 8 curricular, execução opcional e isolada, sem inferência de executabilidade a partir de linguagem. Revisão Swing após ambiente estabilizado.

### Aceite mínimo do piloto

Do bit à imagem: seis unidades, 46 capítulos, 33 atividades, quatro entregas; ordem recomendada A,B,C,E,D,F, E independente de D. Conferir relações no plano. Testar leitura de todos os capítulos, tabelas e código sem truncamento, pista/solução por ação, seis critérios qualitativos com retomada, progresso independente, consulta livre mesmo sem capacidade executável, atualização com revisão incompatível e preservação de respostas. Exercícios de aula e revisão atuais continuam com seus oráculos. Fixtures negativas e positivas de contrato compartilhadas com Library e Cryptotheca; execução Android física e validação criptográfica descartável em marcos próprios.

Pontos ainda abertos: serialização, IDs definitivos, representação de texto enriquecido, revisão de progresso, limites, versão/envelope, política de atualização. Registrar decisão e evidências em STUDY/MULTI/DATA/CATALOG conforme responsável. Este complemento não altera código nem autoriza implementação ou produção. Revisão documental e de componentes selecionados, não auditoria integral.

## LIB-INT-09 — Revisão continuada e variedade de questões

Demanda da mantenedora, 03/12/2026. Complementa LIB-INT-03/04 e REVIEW-001/002. Origem: Library docs/editorial/revisao-continuada.md (planejamento em revisão). Base Pythoteca-2 1e98faa5749ad6c08f6a8a4b4c2b3b32229783da. REVIEW-001.5b já agrega evidências por atividade/revisão/finalidade; 5c implementa seleção adaptativa conservadora determinística, com variedade e prioridade a questões sem resposta confirmada, sem classificar domínio. Não descartar trabalho atual ou afirmar que sorteio, histórico de UI ou domínio já estão implementados. Preservar a sequência de integração do worker e orçamento de armazenamento.

Proposta futura: seleção pseudoaleatória ponderada entre elegíveis, variedade por família/competência, prioridade a questões ainda não respondidas, alternância de conteúdos antigos e novos mesmo após conclusão de disciplina. Sem duplicação de ID dentro da sessão; evitar IDs respondidos entre sessões enquanto houver inéditos adequados. Esgotamento explícito: sessão menor, ampliar filtros voluntariamente ou nova rodada consentida; retentativa de erro e consulta de questões acertadas separadas. Não repetir silenciosamente para preencher quantidade. Fixar seleção ao criar sessão e preservar checkpoint; semente controlável em testes, não sortear novamente na retomada. Manter determinismo dos oráculos existentes e modo manual/diagnóstico; diagnóstico não contamina recuperação.

Distinguir incluída na sessão, visualizada (se registrada), respondida, consultada, assistência e autoavaliação; consulta não é acerto nem nova tentativa. Não interpretar omissão como erro, autoavaliação como acerto objetivo ou erro isolado como déficit definitivo. Evidências por revisão e finalidade, número de observações, motivos e incerteza; associação a competência exige mapa editorial revisado. Permitir declaração de domínio voluntária e reversível por competência/assunto, reduzir ou excluir da revisão habitual por escolha, sem apagar histórico ou impedir consulta. Retomada espaçada ajustável e não obrigatória. Preservar histórico, rascunhos e revisão de conteúdo, limites de armazenamento, privacidade e backup; não implementar retenção destrutiva ou migração semântica implícita.

Aceite futuro: testes de bancos escassos e ampliados, elegibilidade e filtros, ausência de duplicatas e repetição habitual quando há inéditos, esgotamento com escolha, semente/retomada, erros e omissões, consulta sem alterar evidência, domínio reversível, conteúdos antigos em sessões futuras e revisão incompatível preservada. Medir diversidade e cobertura, não prometer diagnóstico infalível nem eficácia por CI. Library ampliará questões por objetivos, variantes genuínas e matérias futuras mantendo schema vigente até acordo. Não copiar atividades Multi para banco nem criar práticas acadêmicas reservadas à mantenedora. Demanda não bloqueia integração Multi; priorização e algoritmo exato aguardam frente responsável. Nenhum código, schema ou manifesto alterado.

### LIB-INT-09 — correção da política de respostas

Solicitação da mantenedora: questões antigas e respectivas respostas/soluções consultáveis apenas após acerto confirmado na revisão pertinente. Erro ou omissão não autoriza gabarito; mostrar feedback de erro sem revelar alternativa correta, solução, explicação reveladora ou destaque eliminatório; permitir nova tentativa sem resposta exposta. Histórico interno preservado e indicadores agregados disponíveis sem revelar itens errados como consulta resolvida. Pistas não reveladoras e método geral permitidos; revisar vazamentos em UI, resumo, histórico, busca, exportação de estudo e ações de consulta. Acerto anterior não desbloqueia revisão semanticamente diferente sem equivalência revisada; domínio voluntário não desbloqueia resposta. Não alterar exemplos resolvidos acadêmicos ou Multi por extensão automática. Proteção pedagógica de apresentação, não confidencialidade criptográfica.

Conflito explícito: REVIEW-001 atual permite consultar solução e autoavaliar texto; deve ser redesenhado para essa política antes de ativá-la. Não declarar texto correto por autocorreção inventada nem liberar referência de resposta pendente para obter autoavaliação. Propor contrato de resposta numérica verificável para fluência de bases (2↔10 prioritária, hexadecimal complementar conforme 107–109); comparar valor e grafia/largura conforme enunciado, sem aceitar base ou dígitos inválidos. Questões abertas sem critério automatizável aguardam decisão de avaliação compatível, sem apagar acervo/histórico. Futuro gerador de instâncias por parâmetros/versão é proposta separada, não execução de código vindo de catálogo; IDs/seleção estáveis, oráculo independente, domínio e esgotamento explícitos. Inicialmente Library produzirá lotes estáticos revisados. Não modificar schema ou runtime neste encaminhamento.

Aceite adicional: quiz errado não revela resposta em nenhum fluxo normal de estudo, acerto libera consulta da revisão pertinente, erro/omissão não aparece no acervo resolvido, nova tentativa preserva histórico, mudança de revisão não herda autorização indevidamente, domínio não desbloqueia solução, consulta não gera acerto; validação numérica de zero, fronteiras, zeros iniciais, largura e símbolos inválidos. Revisar o fluxo discursivo explicitamente com a mantenedora. Esta correção prevalece sobre menções anteriores de consulta livre no banco de revisão.
