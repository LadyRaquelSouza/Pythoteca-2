# Codex Cloud — ambiente de desenvolvimento supervisionado

15/12/2026. Complementa AGENTS.md; não substitui contratos de domínio, roadmaps, permissões do GitHub ou decisões da mantenedora. A Library continua editorialmente conduzida pela mantenedora e ChatGPT. Codex trabalha no consumidor Pythoteca-2; lê a Library como upstream, sem escrever nela. A autorização de conexão de repositório não é autorização de alteração.

## Preparação no Codex Cloud

Na web ou desktop, escolher Work in > Cloud > Select environment > Create environment (ou Settings > Codex Cloud > Environments). Nome sugerido: Pythoteca-2 — desenvolvimento. Conectar a conta GitHub e incluir Pythoteca-2 e Pythoteca-Library; se o seletor admitir apenas um repositório na experiência legada, escolher Pythoteca-2 e obter checkout separado da Library pública por Git, sem credenciais adicionais, com acesso necessário permitido. Não armazenar a Library dentro da árvore rastreada da Pythoteca-2. Identificar ambas as raízes pelo remote, não presumir caminho. Verificar acesso e conteúdo atual antes de desenvolver.

Ambiente privado (Only me). Sem segredos, VPN, tokens pessoais, dados de estudante, chaves de assinatura, credenciais de LLM ou acesso ao Drive. Restringir rede aos destinos de GitHub e dependências necessárias; usar preset de gerenciadores de pacotes e, apenas se necessário, permitir hosts oficiais específicos após conferir a falha de resolução. Não ativar acesso irrestrito. A rede do ambiente de desenvolvimento não autoriza rede no executor Android nem chamadas de avaliação. Instalar a partir de versões realmente fixadas nos arquivos de build e no CI; não atualizar dependências para facilitar setup.

Solicitar na conversa de preparação: conferir Java/JDK, Kotlin e Python exigidos pelo projeto, Gradle Wrapper e hashes versionados, SDK Android/API 35, build-tools 35.0.0, platform-tools, dependências Chaquopy e ferramentas de teste. Ler workflow ARCH-002 e scripts reais; usar as versões correspondentes. Registrar versões efetivas, dependências indisponíveis, testes realmente executados e limitações. Não instalar APK no dispositivo pessoal, não publicar release. Executar smoke tests offline e tentar compilar as variantes debug conforme workflow. Emulador 4/16 KiB e gates físicos não devem ser simulados nem substituídos por compilação JVM. Revisar relatório, salvar e publicar ambiente; tarefas novas reutilizam a configuração, tarefas existentes exigem verificação da própria árvore e referências.

## Leitura obrigatória da Library

Ler na revisão atual da main da Library, no mínimo:

- README.md e modules/README.md (catálogos e contratos de conteúdo).
- docs/editorial/integracao-ecossistema.md (contrato bilateral, fronteiras, decisões H1 e handoffs; ler até o final).
- docs/editorial/integracao/README.md (inventário e contrato candidato Multi; distinguir G1/G2 abertos).
- docs/editorial/controle-fontes-drive.md (estado editorial; não reabrir fontes privadas nem alterar inventário).
- Para Revisão, banco-revisao.md, distribuicao-revisoes.md, revisao-modalidades-avaliacao.md, revisao-protocolo-homologacao.md e revisao-corpus-avaliacao.md em docs/editorial; para domínio longitudinal, os mapas e protocolos correspondentes. Ler os lotes, esquemas, rubricas e validadores afetados; não copiar rótulos esperados para inputs externos.
- Para conteúdo, catálogos catalog/index.json e modules/index.json, schemas e validadores vigentes. Para laboratórios, decisões LANG e referências curriculares pertinentes; para Multi, os planos e unidades afetados. A lista é ponto de entrada, não substitui leitura do contrato efetivo.

O agente deve demonstrar entendimento antes de editar: citar no PR os caminhos e SHA da Library, identificar as decisões vigentes aplicáveis, distinguir o que não está autorizado e explicar como testes verificarão aderência. Caso não consiga sincronizar a main, suspender mudança dependente de contrato. Ao retomar, verificar a base novamente e registrar alterações relevantes. Não interpretar status histórico como decisão nova; corrigir contradições somente na documentação do consumidor quando a decisão da mantenedora for inequívoca, reportar divergências editoriais sem alterar upstream.

## Piloto inicial e ciclo de autonomia

Snapshot de passagem, não fonte de verdade futura: Pythoteca-2 main 3f719cbf57c2d713747bfd4ee7aacdf42fe093e1 (#176, ARCH 49506647834; 18 verificações aplicáveis aprovadas após reteste, árvore idêntica à testada). H2e.4c encerrou a frente offline do piloto; nenhuma chamada real autorizada. Library main 6812572748c6fcd0eb49f3b578853f678e67526c (#145): conferência visual de Modelagem concluída, sem necessidade de novos módulos; 190 questões transversais, 40 rubricas e 308 casos no checkpoint 007. Confirmar os SHAs e PRs reais. PR #159 e #100 independentes; não incorporar cegamente. A próxima decisão de ensaio real de LLM requer autorização específica, verificação vigente de custo zero, privacidade, destino, credencial e transporte; não preencher lacunas com novos modelos ou chamadas. Pode trabalhar offline em etapas já aprovadas e independentes, não substituir a Library nem decidir sozinho novo escopo.

Primeira tarefa recomendada, somente diagnóstico: verificar ambos os repositórios e a toolchain; rodar checks offline existentes; mapear as decisões vigentes da Library às interfaces/testes do app; identificar os próximos incrementos autorizados e bloqueios. Não alterar arquivos nesta primeira tarefa. Entregar relatório conciso com SHAs, comandos/resultados e proposta de objetivo de implementação. Após aprovação do objetivo, executar subtarefas coerentes, testar, corrigir dentro do limite e preparar um PR revisável, sem pedir autorização para cada comando ordinário. Um escritor por repo: não executar simultaneamente com Pythin ou ChatGPT. Não reabrir frentes independentes sem instrução.

## Evidência mínima de entrega

- Base/head e revisão Library efetivamente lida; documentos, decisões, impactos, divergências e teste de aderência.
- Comandos, versões, resultado local e limites; git diff --check; testes novos positivos/negativos; CI exato e revisão humana quando exigida.
- PR e estado do CI (não inventar acompanhamento); preservar gates e falhas anteriores. Merge apenas com autorização expressa na tarefa e verificações do AGENTS.md; nunca configurar automerge global ou bypass.
- Próximo incremento, bloqueios e checkpoint no diário existente. Se credencial, gasto, dados pessoais, conexão real, segurança, mudança curricular, teste físico ou decisão fundamental forem necessários, parar nessa fronteira.

Não é necessário criar roadmap, progresso e decisões paralelos: usar documentação existente. O ambiente Cloud ainda não foi configurado/testado pela mantenedora nesta rodada; este guia e AGENTS.md são preparação do repositório, não uma confirmação de disponibilidade ou de acesso na conta.

Referência oficial: https://help.openai.com/pt-br/articles/20001545-using-codex-cloud e https://learn.chatgpt.com/docs/environments/cloud-environments (consultadas em 15/12/2026).
