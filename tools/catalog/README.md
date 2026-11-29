# Preparador de publicação (experimental)

Requisitos: Bash e JDK 17 ou posterior. Executar a partir de uma revisão confiável da Pythoteca-2, em computador local. Nenhuma instalação de dependência, rede ou chave privada é necessária para preparar o conteúdo.

```bash
bash tools/catalog/publisher.sh prepare /caminho/Pythoteca-Library /caminho/staging-novo 1
```

O número 1 é apenas exemplo para primeira publicação; jamais reutilizar geração para conteúdo diferente. Conferir a última geração publicada e manter registro independente antes de assinar. A origem deve ser estática, revisada e sem modificações concorrentes; staging deve ser um diretório novo fora dela, sob controle exclusivo da mantenedora. A ferramenta valida índice e hashes, não gera índice novo nem revisa conteúdo pedagógico ou material privado. Copia somente aulas indexadas, índice e manifesto binário. Não altera a origem. Não publicar staging incompleto.

A assinatura destacada ainda depende do procedimento privado a homologar. Depois de obter manifest.sig e a chave pública confiável no formato DER SPKI por canal independente:

```bash
bash tools/catalog/publisher.sh verify /caminho/staging-novo /caminho/public.der 1
```

Verificar geração, conteúdo e arquivos autorizados antes de publicar. A ferramenta não faz commit/push nem verifica arquivos extras não indexados; não publicar o diretório inteiro sem revisão. Não confundir chave pública recebida junto da publicação com âncora confiável. Nunca colocar chave privada na árvore Library, Pythoteca-2, staging ou CI público. Não usar material real antes de homologação do assinador e política de provisionamento.
