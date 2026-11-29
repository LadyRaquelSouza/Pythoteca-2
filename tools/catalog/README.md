# Preparador de publicação (experimental)

Requisitos: Bash e JDK 17 ou posterior. Executar a partir de uma revisão confiável da Pythoteca-2, em computador local. Nenhuma instalação de dependência, rede ou chave privada é necessária para preparar o conteúdo.

```bash
bash tools/catalog/publisher.sh prepare /caminho/Pythoteca-Library /caminho/staging-novo 1
```

O número 1 é apenas exemplo para primeira publicação; jamais reutilizar geração para conteúdo diferente. Conferir a última geração publicada e manter registro independente antes de assinar. A origem deve ser estática, revisada e sem modificações concorrentes; staging deve ser um diretório novo fora dela, sob controle exclusivo da mantenedora. A ferramenta valida índice e hashes, não gera índice novo nem revisa conteúdo pedagógico ou material privado. Copia somente aulas indexadas, índice e manifesto binário. Não altera a origem. Não publicar staging incompleto.

A assinatura local experimental requer OpenSSL, Git e utilitários GNU do Linux. Após revisar a publicação, fornecer chave privada PKCS#8 PEM criptografada já provisionada (permissão 600, fora de qualquer repositório e staging) e chave pública DER SPKI confiável obtida por canal independente:

```bash
bash tools/catalog/sign.sh /caminho/staging-novo /caminho/privada.pem /caminho/public.der 1
```

Digitar a senha somente no prompt do OpenSSL. O assinador verifica a geração exata e todos os arquivos antes de assinar; verifica a assinatura com a chave pública fornecida antes de instalar manifest.sig sem sobrescrever. Não executar código de PRs com chaves reais; usar revisão confiável previamente auditada. Não criar chave permanente antes de aprovar política de provisionamento, backup, rotação, revogação e controle de geração. Staging e host sob controle exclusivo, sem modificações concorrentes. A assinatura não comprova que conteúdo foi editorialmente revisado. Para verificação independente:

```bash
bash tools/catalog/publisher.sh verify /caminho/staging-novo /caminho/public.der 1
```

Verificar geração, conteúdo e arquivos autorizados antes de publicar. A ferramenta não faz commit/push nem verifica arquivos extras não indexados; não publicar o diretório inteiro sem revisão. Não confundir chave pública recebida junto da publicação com âncora confiável. Nunca colocar chave privada na árvore Library, Pythoteca-2, staging ou CI público. Não usar material real antes de homologação do assinador e política de provisionamento.

## Provisionamento local experimental

Após aprovação da política e do CI, executar em revisão confiável, fora de árvores Git, com diretório pai pertencente à mantenedora e sem escrita de grupo/outros:

```bash
bash tools/catalog/keygen.sh "$HOME/.pythoteca-publication-key"
```

O destino não pode existir. OpenSSL solicita senha e confirmação, depois solicita novamente para extrair a chave pública e testar assinatura. Use senha forte exclusiva; nunca forneça em argumentos, chat ou arquivos de log. O diretório contém private.pem (secreto cifrado), public.der e fingerprint.sha256. Guardar backup cifrado separado e senha separadamente; conferir public.der contra fingerprint registrado por canal independente. Não publicar a pasta. Somente public.der e fingerprint podem ser compartilhados. Ainda não criar identidade definitiva antes de homologação e aprovação da política. Não há provisionamento automático no APK.
