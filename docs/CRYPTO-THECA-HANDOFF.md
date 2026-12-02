# Contrato experimental de montagem e assinatura da Pythoteca Suite

## Escopo APK-001.4a

Revisão de referência: ec4958358dc20d6b85145b141430d592c8d64416. Cryptotheca: f0b999e0acccfac6e0a9e302a5357bdadd85d598, homologada experimentalmente no Garuda com APK sintético. Produção continua bloqueada.

## Contrato existente

Os módulos reader, executor e installer usam applicationId br.com.pythoteca.experimental.<módulo>, versionCode 1, minSdk 29 e targetSdk 35. O Installer verifica SHA-256 dos dois APKs incorporados, identidade de pacote, versão, ABI e certificado único igual ao seu próprio certificado. Reader e Executor dependem de identidade comum para a permissão IPC de assinatura. O teste IPC não integra a distribuição.

tests/prepare-suite.py atualmente recebe APKs debug já assinados, gera assets/reader.apk, assets/executor.apk e assets/suite.properties, e verifica a Suite debug. O workflow ARCH-002 testa os APKs debug exatos em ambientes de páginas de 4 e 16 KiB. Esse fluxo permanece independente e não será convertido em fluxo de publicação.

## Novo fluxo em dois ambientes

1. Compilação confiável de uma revisão fixa: produzir Reader e Executor genuinamente não assinados, sem criar ou carregar chaves de distribuição. Registrar revisão, variante, ferramentas, SHA-256, pacote, versão e evidência de ABI/ELF. Não remover assinaturas de APKs debug existentes para simular essa origem.
2. Aprovação independente: conferir proveniência e digests dos arquivos, sem tratar o relatório do build como autenticação suficiente. Transferir somente APKs e dados públicos.
3. Assinatura local: Cryptotheca verifica os bytes aprovados, metadados, ausência de assinatura e alinhamento; assina Reader e Executor usando identidade descartável pythoteca/android-signing/test e fingerprint de certificado previamente confirmado. Nenhuma chave, senha ou cópia de recuperação vai ao GitHub ou ambiente de build.
4. Montagem confiável: retornar somente os dois APKs assinados, seus digests e fingerprint público. Conferir assinaturas V2/V3, pacote, versão, ABI e digest esperado antes de montar os três assets. Gerar suite.properties no formato existente, a partir dos bytes efetivamente incorporados. Rejeitar arquivos adicionais ou destinos antigos; preservar a montagem debug separada.
5. Compilar Installer não assinado na mesma revisão, com os assets verificados. Registrar digest, revisar permissões (sem INTERNET e com REQUEST_INSTALL_PACKAGES), metadados e conteúdo incorporado.
6. Assinatura local do Installer: antes da senha, confirmar que os APKs internos e suite.properties correspondem aos componentes aprovados. Assinar com a mesma identidade. Verificar novamente o resultado, inclusive os componentes internos. Não publicar automaticamente.
7. Teste de instalação e IPC: usar exclusivamente identidade descartável, testar os artefatos efetivamente assinados e registrar digests, instalação, atualização e compatibilidade 4/16 KiB. Evidência debug não é evidência da variante assinada pela Cryptotheca.

## Decisões e gates

- Não usar a variante release automaticamente: o Reader usa BuildConfig.DEBUG como parte do gate de confiança do catálogo experimental. Avaliar essa semântica antes de definir uma variante unsigned dedicada. Não alterar o gate para habilitar distribuição de produção.
- Não executar Gradle, scripts de build externos ou APKs no ambiente de assinatura com acesso ao cofre.
- Não aceitar certificado esperado derivado exclusivamente dos APKs recebidos. A confiança deve vir de referência pública autenticada independentemente.
- Preservar a identificação de origem dos artefatos; SHA-256 confirma igualdade de bytes, não proveniência por si só.
- A montagem precisa ser verificada novamente no ambiente de assinatura, sem confiar apenas no script do build.
- As ferramentas Android SDK e suas dependências ainda exigem auditoria de integridade; o alinhamento ZIP não comprova alinhamento ELF.
- Manter a política de produção bloqueada, backup/recuperação Android e homologação física pendentes.

## Próximos incrementos

APK-001.4b: variante experimental unsigned e testes de ausência de assinatura, preservando o comportamento debug. APK-001.4c: contrato de transferência e montagem a partir de componentes externos autenticados. APK-001.4d: verificação de conteúdo da Suite pela Cryptotheca, antes e depois de assinar. APK-001.4e: integração com APKs reais e identidade descartável, com evidência de instalação e IPC.

Este documento define o contrato; não implementa variantes nem modifica workflows.

## APK-001.4e1 — transferência dos candidatos reais

ARCH-002 exporta um artefato separado external-signing-candidates-<run_id>-<run_attempt>, contendo somente Reader e Executor não assinados, seus SHA256SUMS, relatórios badging, TESTED_COMMIT, VARIANT e aviso de escopo. O Installer com assets fictícios não integra esse artefato. Nenhum keystore ou senha é transferido. O identificador do commit identifica o checkout efetivamente compilado (em PR pode ser commit de merge de teste); não equivale automaticamente à revisão main aprovada. O artefato é candidato à revisão independente, não publicação nem prova de execução dos binários unsigned. Confirmar proveniência, revisão, ferramentas, digests e evidência ELF da variante antes de aceitar assinatura. Os testes runtime debug existentes não qualificam estes bytes. APK-001.4e2 deverá conferir os candidatos reais na Cryptotheca e organizar montagem externa, sem executar Gradle no ambiente com acesso ao cofre.
