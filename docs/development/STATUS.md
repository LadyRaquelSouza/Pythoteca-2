# Estado atual e retomada

Atualização: 27/11/2026 (data local do projeto).

## Base

Pythoteca-2, main após PR #9: db1ef21cadbb8167ef72ee8e9a8d9fb7db04a9e5.
ARCH-002e2 aprovado experimentalmente no head 417dbf16d821c9b8842430b749a35f917caf002a, execução 46091383922, tentativa 2, 10/10 jobs considerando as duas tentativas.
https://github.com/LadyRaquelSouza/Pythoteca-2/actions/runs/46091383922

## Continuidade documental

PR #10 integrado em 17733b8fa87a0c40c9f3b022f40b1c371b427a35; head 5c41c49, run 46094319345, 12/12 jobs aprovados. Classificação conservadora de mudanças: README.md e docs/**/*.md dispensam testes funcionais quando exclusivos; workflow e demais arquivos exigem bateria completa. Caminho misto validado; este PR documental deve validar a dispensa de emuladores.

Library PR #33 integrado c8d61b34; run 46095204983 aprovado. Pythoteca-2 PR #11 integrado cf29e09; run 46095232924 classificação/documentação aprovadas, todos os jobs funcionais dispensados conforme previsto.

## Etapa atual: ARCH-002e3.2 (coleta inicial aprovada, inventário incompleto)

Library PR #34 integrado em 94c5b8c; Pythoteca-2 PR #13 integrado em 32533d9. Plano e inventário declarado em [ARCH-002e3.2](ARCH-002e3.2.md). PR #15 integrado em 9f1deef, run 46099960779 tentativa 2 12/12; artefato 15245023465 conferido. PR #16 integrado em 28ec9a6. FAILED classificados como configurações auxiliares/não resolvíveis; coleta runtime explícita implementada na branch arch/002e3-runtime-resolution. PR #17 integrado 16b1f54; run 46101776466 tentativa 2 12/12, seis classpaths sem falhas. Inspeção ampliada 138/138 ELF com p_align mínimo 16384; licenças preliminares. PR #18 integrado 1d0adc8. PR #19 integrado 12b1dba; run 46103424860 tentativas 7/12, 10/12, 12/12; log de build confirma 138 ELF, zero erros, cinco candidatos a avisos. Artefato JSON ainda a revisar. Versões nativas e avisos ainda incompletos; preparar homologação física. Sem novas dependências.

PR #12 integrado em 9a12903fec91344ce632b3c5457c213bf44fe7d3. ARCH-002e3.1 concluída experimentalmente: head f63d452, run 46095581452, tentativa 1: 10/12; tentativa 2: 12/12. Falhas intermitentes preservadas no [registro do Wrapper](ARCH-002e3.1.md).

Plano detalhado: [ARCH-002e3](ARCH-002e3.md).

1. PR #33 da Library concluído.
2. Gradle Wrapper versionado e verificado no CI: concluído.
3. Inventariar dependências, licenças e bibliotecas nativas, inclusive conteúdo empacotado internamente; revisar alinhamento ELF e demais requisitos aplicáveis.
4. Validar documentação oficial sobre 16 KB e propriedades de compatibilidade. Leitura das propriedades não comprova seu efeito.
5. Testar no Moto G05 real: confirmar Android, ABI, RAM e tamanho de página; instalar APKs experimentais e registrar resultados. Não alegar homologação física antes disso.
6. Revisar estabilidade do CI, remover intervenções desnecessárias no launcher e corrigir verificações de controle que não abortem corretamente. Manter evidências de falhas intermitentes.

## Restrições e decisões

Android 15/API 35 prioritário; API 29–34 secundário; API <=28 fora do escopo; API >=36 progressivo. Moto G05 única referência física ativa; Galaxy A06 adiado.
Leitor Kotlin/Compose Material3, executor Chaquopy em APK/UID separado, sem INTERNET; IPC autenticado por assinatura e UID. Não executar código arbitrário no leitor.
Suite experimental compilada e inspecionada; instalação multi-package ainda não homologada.
Catálogo assinado, cache offline e proteção contra rollback planejados; GUI Python ainda em investigação.
Identidade visual aprovada como direção: glassmorphism verde/preto/branco/cinza, contraste acessível e fallback de desempenho. Logo final não aprovado.
Licença do projeto ainda não decidida. Sem chaves privadas ou material acadêmico privado no repositório público.

## Retomada

Conferir main, PRs e CI antes de editar. Ler histórico e ADR-001. Abrir etapa com plano registrado antes da implementação. Não fazer merge funcional sem evidência do head exato e critérios de aceite. Registrar bloqueios e próximo passo antes de encerrar a sessão.

## Prioridade de produto esclarecida pela mantenedora
Uso inicialmente pessoal, conectado por padrão. Offline não é prioridade arquitetural; download de aulas para estudo sem conexão permanece requisito secundário. Não ampliar complexidade offline sem necessidade concreta. Executor sem INTERNET continua decisão independente de segurança. A distribuição Suite offline é decisão técnica anterior, não requisito de uso diário; reavaliar seu escopo separadamente, sem revogação automática.

## Frente paralela: DISTRIBUTION-001
PR #20 integrado em af823ee. Plano experimental em [DISTRIBUTION-001](DISTRIBUTION-001.md). Implementação pendente; não autoriza distribuição de produção nem encerra ARCH-002e3. Priorizar instalação pessoal verificável e preservar APKs independentes.

DISTRIBUTION-001: PR #21 integrado 53e54d1; implementação inicial na branch distribution/001-implementation. PR #22 integrado em 8837980, run 46106132067 tentativa 2 12/12; empacotamento aprovado. Implementar testes de instalação e tratar ciclo de vida, concorrência e callback antes de homologar. ARCH-002e3 permanece aberta; sem assinatura permanente.

## Próximos marcos do produto
[Sequência e frentes paralelas](PRODUCT-NEXT.md). Iniciar BRAND/DESIGN/UI; testes Suite e pendências ARCH em paralelo. Pythoteca por dentro ainda requer consolidação de inventário/ELF e distribuição.

A urgência das provas é meta de entrega, não requisito arquitetural. Preservar critérios originais, contratos evolutivos e gates de segurança; se houver conflito, adiar a entrega. Ver regra de prioridade em PRODUCT-NEXT.md.

## Investigação multilinguagem
[LANG-001](LANG-001.md): contrato comum, Portugol Studio, Java 8 e emulação pedagógica Swing (LANG-002–004), com escrita autônoma e auxílio gradual. Viabilidade não demonstrada; manter Library intacta até matriz de capacidades homologada. Preparar contratos antes de consolidar formatos de exercícios, sem reduzir segurança ou interromper frentes independentes.

LANG-001: PR #24 integrado 9c9e535. Contrato de domínio candidato e testes JVM na branch lang/001-contract; aguardar CI. Triagem documental de três motores Portugol, nenhum escolhido. Transporte e execução permanecem pendentes; Library intacta.

LANG-001 PR #25 integrado 475063b, run 46108917849 tentativa 3 12/12. LANG-002: [corpus e candidatos](LANG-002.md) na branch lang/002-conformance; referência oficial e execução isolada pendentes. Sem dependência ou alteração na Library.

LANG-002 PR #26 integrado cd49118, run 46111252518 12/12 tentativa 1. LANG-002.1 branch lang/002-harness prepara resolução sem scripts e harness; revisar lockfile/licenças e isolamento antes de executar motor. Nenhuma execução ainda.

LANG-002.2: PR #27 integrado d113d69; artefato de dependências conferido, lockfile versionado e execução offline em contêiner na branch lang/002-isolated-run. Aguardar evidências por caso; referência Studio, licenças e Android pendentes.

LANG-002.3: PR #28 integrado 897281c; LANG aprovado, ARCH tentativa 2 12/12. Candidato Portugol Mobile indicado pela mantenedora, ensaio comparativo isolado na branch lang/002-mobile-comparison, sem adoção GPL nem integração Android. Aguardar CI e revisar saídas brutas, eco, licenças e referência oficial.

LANG-002.4: PR #29 integrado 401ee7a; LANG primeira tentativa, ARCH quinta 12/12. Artefatos comparativos conferidos, digest Node fixado, corpus ampliado a 22 casos e harness oficial preparado (ainda não executado). Referência, GPL e Android pendentes.

LANG-002.5: PR #30 integrado dcded01; LANG primeira tentativa, ARCH terceira 12/12. Decisão aprovada: Mobile prioritário, Design Líquido reserva sob dispatch explícito. Branch lang/002-reference inspeciona distribuição oficial standalone sem executar; hash independente ausente, referência ainda não medida. Aguardar inventário e revisar antes de extração/execução. GPL, Android e Library pendentes.

LANG-002.6: PR #31 integrado fc6f3e3; inventário oficial e Mobile verificados localmente. Branch lang/002-reference-run fixa hash observado e prepara execução dos 22 casos em contêiner offline; CI pendente. ARCH terceira tentativa 12/12, causas das falhas não verificadas. Sem adoção de motor, app ou Library.

LANG-002.7: PR #32 integrado 3e52378; referência oficial CI aprovado, ARCH segunda tentativa 12/12. Branch lang/002-console-events implementa separação limitada de eco/saída e gate de 22 fixtures. Aguardar CI e revisar dados; licença GPL, runtime Android e integração Library pendentes.

LANG-002.8: PR #33 integrado 46049a5; gate Mobile 22/22 critérios, ARCH terceira tentativa. Branch lang/002-android-js-probe testa expressão fixa via WebView no executor, sem GPL ou código arbitrário. Aguardar CI; avaliação de isolamento, provedor, licença e cancelamento pendentes. Retomar UI em branch independente.

PR #34 integrado 5ef3aaa, ARCH run 46164097073 tentativa 1 12/12, JS probe fixa validada pelo teste instrumentado completo. Branch ui/001-study-shell inicia UI-001, tema e navegação com estados honestos de indisponibilidade, sem dados reais. Aguardar CI e revisar navegação; catálogo, trilha calculada, persistência, logo final, acessibilidade física pendentes. LANG-002.9 e GPL permanecem independentes.

PR #35 integrado 84ad719, head 1d1fdc1, ARCH 46167497972 tentativas 10/12,11/12,12/12; navegação validada 4K/16K. CATALOG-001.1 branch catalog/001-metadata-contract: auditoria Library b327b53, 48 entradas incluindo demo, teto candidato 4 MiB; domínio de metadados e gate JVM implementados, aguardando CI. Sem acesso remoto ou alterações Library.

CATALOG-001.1 PR #36 integrado 6729052; ARCH 46174134207 10/12,11/12,12/12; CATALOG_METADATA_OK na primeira tentativa. Branch catalog/001-strict-json implementa decoder restrito e CI com Library b327b53, 47 aulas de estudo. Autenticação, rede, cache e schema de aulas pendentes. Aguardar CI.

CATALOG-001.2a: PR #37 integrado f12a736, Library 46181330576 primeira tentativa CATALOG_LIBRARY_47_OK, ARCH 46181330512 segunda tentativa 12/12. CATALOG-001.2b: [contrato de confiança](CATALOG-TRUST.md), branch catalog/001-signature, verificador e testes efêmeros implementados; aguardar CI. Sem chaves reais, rede ou alteração Library.

Implementação concluída para revisão: CatalogMetadata/CatalogJson aceitam exclusivamente schema 2, caminhos modules/, disciplina python admitida para expansão futura. CatalogTrust usa PYTHCAT2, 60 bytes (8 magic + 8 geração + 4 tamanho + 32 hash + 8 reservado), assinatura RSA3072 de 384 bytes, rejeita formato experimental anterior. Gates atualizados para 45 aulas reais; CI extrai somente modules. Limites anteriores preservados. Testes de rejeição v1 e manifesto antigo, expansão Python sintética e anti-rollback. CI pendente; cache atômico próximo. Nenhuma alteração na Library.

PR #39 integrado c370fd7, Library 46186281907 primeira tentativa CATALOG_TRUST_LIBRARY_45_OK, ARCH 46186281997 terceira tentativa 12/12. CATALOG-001.3: branch catalog/003-atomic-cache implementa CatalogCache.java, arquivo único autenticado, lock, fsync, rename atômico, rejeição de cache inválido, exceção explícita de commit indeterminado. Gate CatalogCacheTest.java cobre reabertura, rollback, concorrência entre threads/instâncias, falhas injetadas e truncamento. CI pendente. Lock entre processos não testado por processos distintos; morte abrupta, temporários órfãos, durabilidade de energia e compatibilidade Android pendentes. Não guarda aulas/progresso e não altera Library. Próximo: homologação Android e política de publicação.

PR #40 integrado cbb2d13; Library 46189400095 CATALOG_CACHE_OK, ARCH 46189400144 terceira tentativa 12/12. Implementação Android: AndroidCatalogCacheCheck replica cenários JVM em diretório temporário noBackupFilesDir, com chave efêmera, limpeza e testes de concorrência entre threads. ProtocolTest full exige sucesso antes das sondas IPC; ipc-negative.sh exige CATALOG_ANDROID_CACHE_OK e código -1 em 4K/16K. Modos ping/python isolados intactos. CI pendente; API29, Moto G05, morte abrupta, processos distintos e durabilidade física não homologados. Sem alteração Library ou permissões.

PR #41 integrado ef9d6f7; ARCH 46194158262 segunda tentativa 12/12, runtime 141135238516 confirmou CATALOG_ANDROID_CACHE_OK 4K/16K. CATALOG-001.5a branch catalog/005-publisher: preparador Java 17 e launcher Bash, verificação pública DER, staging fora da origem, hashes e tamanho de todos os arquivos indexados, testes de adulteração/ausência/symlink e chave efêmera. Gate Library CATALOG_PUBLISHER_LIBRARY_OK pendente. Não assina com chave real, não publica, não gera índice, não valida esquema interno das aulas. Origem e staging devem estar sob controle exclusivo e sem alterações concorrentes; não há defesa contra processo local hostil. Próximo: assinatura OpenSSL interoperável, política de chave e publicação. Sem alteração Library.

PR #42 integrado 2bb81d6, Library 46242719330 CATALOG_PUBLISHER_LIBRARY_OK, ARCH 46242719297 segunda tentativa 12/12. CATALOG-001.5b branch catalog/005b-signing: sign.sh exige PEM PKCS8 cifrado, proprietário local e permissões restritas, fora de árvore Git/staging/repo; OpenSSL prompt nativo, validação Java antes/depois, assinatura temporária e instalação via hard link sem sobrescrever. Gate Python CatalogSigningTest.py com chaves e senha descartáveis de CI, 45 aulas reais, senha/chave/geração incorreta, permissões amplas, adulteração e repetição. Teste usa stdin sintético, não PTY interativo real; CI pendente. Sem chave definitiva, push ou alteração Library. Política de gerenciamento e publicação ainda pendente.

PR #43 integrado 4639147; Library 46287895550 CATALOG_OPENSSL_INTEROP_OK, ARCH 46287895523 segunda tentativa 12/12. CATALOG-001.5c: keygen.sh cria diretório novo 0700, PEM cifrado 0600, SPKI DER e fingerprint SHA256, prova de assinatura OpenSSL local e limpeza de arquivos de teste. Recusa árvore Git, destino existente, pai sem propriedade local ou com escrita de grupo/outros. CatalogKeygenTest.py usa PTY e senha descartável, testa permissões, recusa sobrescrita e árvore Git, restauração por DER idêntico. CI pendente. Teste de restauração compara identidade pública, não simula perda de mídia; sem chave real, rotação implementada, contador transacional, provisionamento APK ou alteração Library. Política continua proposta, próxima aprovação explícita antes de geração definitiva.

PR #44 integrado b350eeed, Library 46296971869 CATALOG_KEYGEN_OK/CATALOG_KEY_RESTORE_OK, ARCH 46296971815 segunda tentativa 12/12. CATALOG-001.6a branch catalog/006-transport: CatalogTransport.java cria URLs exclusivamente para commit fixo e paths permitidos, HTTPS padrão sem redirects, limites/timeout/encoding e verificação de hash da aula, refresh via cache autenticado. Gate CatalogTransportTest.java verifica paths, endereços especiais comuns, tamanhos, truncamento, orçamento e interrupção. CI pendente. DNS prévio não vincula socket, classificação IP não exaustiva, timeout não absoluto, TLS e HTTP reais não testados; não habilitar INTERNET nem usar em produção até resolver essas limitações. Referência atualizável e política de publicação pendentes. Library intacta. Próximo: transporte com resolução vinculada e testes de integração TLS/HTTP; em paralelo preservar frentes de conteúdo e linguagens.

PR #45 integrado 3c6ef29; Library 46299042805 CATALOG_TRANSPORT_POLICY_OK, ARCH 46299042817 segunda tentativa 12/12. CATALOG-001.6b: branch catalog/006b-bound-dns substitui HttpsURLConnection por adaptador OkHttp 4.12.1 candidato, dependência apenas reader, DNS fechado retorna lista validada ao roteamento, configuração dedicada sem proxy/redirect/cache/cookies/auth, timeout por chamada. JVM testa cópia defensiva, resposta mista e host indevido; Android testa callback e configuração efetiva via CATALOG_BOUND_HTTP_ANDROID_OK. CI pendente; resolução de artefato/versões transitivas/licenças e manifests precisam revisão. Não houve conexão TLS real, permissão INTERNET explícita, chave permanente ou alteração Library. Verificar manifest mesclado inclusive permissões transitivas antes de merge. Próximo: integração controlada TLS/HTTP, cancelamento e inventário, descoberta de publicação e conteúdo.

PR #46 head inicial b4bc50972dd09c3f3cfb0526e566d25ae3e50c7f: Library 46303201250 aprovada na primeira tentativa; ARCH 46303201279 falhou na quarta tentativa, job build 141486925502. Gradle resolveu okhttp 4.12.1 e okio-jvm 3.6.0; compilação :reader:compileDebugAndroidTestJavaWithJavac falhou em AndroidBoundHttpCheck.java linha 28 por referência Authenticator ambígua (java.net.* e okhttp3.*). Commit 35cd031454231ee121d6c3fcadb2fdaea1052457 substitui imports genéricos por explícitos; sem alteração de comportamento, versões ou controles. Runtime e matriz isolada ficaram skipped na tentativa 4 devido ao build. Não repetir execução do head antigo; validar novo head após correção e revisar inventário/manifests antes do merge.

PR #46 integrado f0c0ebf4; Library 46308339888 e ARCH 46308339899 primeira tentativa, 12/12, CATALOG_BOUND_HTTP_ANDROID_OK 4K/16K. Inventário 15329067255 SHA256 conferido, 88 componentes no reader, OkHttp/Okio exclusivos do reader, 138 ELF sem erros; licenças completas e revisão de segurança pendentes. CATALOG-001.6c: modo instrumentado catalog-network e tests/catalog-network.sh preparados, SHA256 de índice fixo 63c15da4aa19048e52bda811e08c1f05e2a040ed7bdcb57d6183a6122572e265 (13994 bytes) calculado dos bytes base64 do blob ba9a1354dc92bf9d0142aa7ea67b51ffdd1f1f73, gate independente sha256sum no CI. Sonda baixa índice, verifica 45 entradas, baixa aula101 e rejeita 404. INTERNET somente manifest debug reader, cleartext false no principal, gate leitor/executor. Não integra UI, não instala catálogo não assinado, não publica Library. CI normal compila sonda mas não a executa; execução TLS real opt-in e testes negativos de certificado/cancelamento ainda pendentes. Próximo: executar sonda em workflow controlado e conferir manifests finais, depois descoberta de publicação e parser de aulas.

PR #47 integrado 1955647; Library 46311234596 primeira tentativa, digest confirmado; ARCH 46311234654 quinta tentativa 12/12, runtime 141522410313 aprovado 4K/16K. CATALOG-001.6d branch catalog/006d-live-gate: workflow catalog-network.yml independente compila leitor/instrumentação, verifica wrapper/permissão, registra commit e hashes APK, dois jobs Android15 separados com verificação de PAGE_SIZE e marcador CATALOG_LIVE_HTTPS_OK/código -1. Preserva evidências e logs de falha. CI pendente; não afirmar conexão real aprovada antes do resultado. Sem chave real, conteúdo publicado ou alteração Library. Próximo: revisar execução, testes negativos TLS/cancelamento e descoberta de publicação.

PR #48 integrado b8fd00d; live 46319932812 primeira tentativa, CATALOG_LIVE_HTTPS_OK em 4096 e 16384, ARCH 46319932795 segunda tentativa 12/12. CATALOG-001.6e branch catalog/006e-tls-negative: AndroidCatalogTlsCheck usa CA e leaf descartáveis, MockWebServer ligado explicitamente a 127.0.0.1 e porta efêmera, cliente derivado do builder real com DNS/CA modificados exclusivamente na instrumentação. Controle positivo, CA não confiável, hostname errado, redirect 302 não seguido, gzip inesperado, cancelamento Call após chegada ao servidor sem resposta. okhttp-tls e mockwebserver 4.12.1 apenas androidTestImplementation; revisar classpaths e licenças antes de merge. Modo catalog-tls e gate CATALOG_TLS_NEGATIVE_OK após sonda pública em ambos emuladores; CI pendente. Não há cancelamento de refresh completo, proteção contra DNS bloqueante, identidade definitiva ou alteração Library. Próximo: validar resultados, depois contrato de descoberta consistente de publicações e carregamento de aulas.

CATALOG-001.7a implementado na branch catalog/007-discovery: CatalogDiscovery.java recebe ponteiro fixo de 41 bytes (SHA40 minúsculo + LF), resolve uma única referência por refresh, usa CatalogTransport e cache autenticado, devolve handle de publicação associado ao commit e permite aulas apenas por ID presente no índice verificado. BoundCatalogHttp.discovery() usa cliente dedicado existente. CatalogDiscoveryTest.java cobre ponteiros inválidos, sequência exata de URLs, mudança de ponteiro sem trocar snapshot ativo, atualização, rollback, assinatura incorreta, aula adulterada, ID não autorizado e falhas preservando cache. Gate CATALOG_DISCOVERY_OK pendente. Referência mantida apenas em memória; cache não persiste SHA, handles antigos podem continuar lendo snapshot autenticado antigo, sem garantia de frescor nem cancelamento completo. Não foi criado current.txt real, chave de produção ou alteração Library. Próximo: persistência coerente de referência e publicação experimental com fixture autenticada; parser de aulas em frente independente.

CATALOG-001.7b implementado: envelope PYTHLOC1 + SHA40 ASCII + manifesto/assinatura/índice, compatível com leitura PYTHCAT2 legado; CatalogCache.Stored separa localizador não autenticado de catálogo verificado, instalação única sob lock e rename atômico. CatalogTransport.refresh persiste SHA junto ao snapshot, CatalogDiscovery.loadPublication reabre referência sem rede; aula continua verificada por hash. Testes JVM/Android de legado, reabertura, mesma geração, preservação em falha pré-rename, incerteza pós-rename, rollback, SHA inválido e nova geração sem referência; teste JVM de recuperação e download por snapshot. CI ainda pendente; sem teste de morte real de processo, queda de energia, chave real ou alteração Library. Próximo: parser de aulas e publicação experimental autenticada.

STUDY-001.1: auditoria básica dos 45 módulos fixados concluída em lotes; implementação StudyLesson.java e LessonParser no pacote catalog, modelo imutável e estrito v2 (quiz/text, expected null, required boolean), validação de hash/tamanho e identidade completa contra metadados fornecidos pelo catálogo autenticado. UTF-8 estrito, chaves duplicadas rejeitadas, profundidade 8 e 200000 valores como limites defensivos provisórios (avaliar memória física), texto inerte, IDs locais de exercício/opção, listas imutáveis. CatalogStudyTest.java testa casos positivos/negativos sintéticos e corpus fixado de 45 aulas, 1878 exercícios e 461 essenciais esperados conforme auditoria editorial; incluído em tests/catalog-metadata.sh. CI ainda não executado neste head; não afirmar compatibilidade integral antes do gate. Não há renderização, compilação, progresso ou distribuição de Multidisciplinas implementados. Library intacta. Próximo: validar CI e conectar leitura ao handle autenticado, depois interface e contratos dos demais acervos. Evidências PR51 e requisitos editoriais em STUDY-001.md.

PR52 head 4a4f3be476a8145410ce97ba9fae35a49bcf31df: ARCH 46336935618 tentativa 2 sucesso; Library 46336935682 job 141579315159 STUDY_LESSON_OK, percorreu os 45 módulos sem erro de parser, falhou apenas asserção agregada linha 64. Contagem independente por leitura dos 45 JSONs no SHA b327b53bbf36a0c4d66583963105cd5c1c3b82c4: 360 capítulos, 1878 exercícios, 464 essenciais. Totais editoriais 1878/461 não devem substituir contagem do snapshot. Gate corrigido mantendo asserções exatas e diagnóstico de totais. Live 46336935621 jobs 141580002986 e 141580003128 ambos UnknownHostException; não alterar política de rede. Novo head deve passar CI; sem merge antecipado.
