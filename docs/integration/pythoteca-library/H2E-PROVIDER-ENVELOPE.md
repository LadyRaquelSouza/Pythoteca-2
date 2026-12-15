# H2e.4a: revisão em papel de um envelope externo (15/12/2026)

GroqCloud Chat Completions, com `openai/gpt-oss-20b`, é um candidato para fabricar fixtures, não uma seleção de produção. A documentação de [Structured Outputs](https://console.groq.com/docs/structured-outputs) inclui esse modelo em modo estrito e não suporta ferramentas ou streaming nesse modo. A [referência da API](https://console.groq.com/docs/api-reference) distingue o envelope da resposta do JSON textual de `choices[].message.content`. O formato estrito não prova completude, autoria, correção pedagógica ou gratuidade. Nenhuma conta, credencial, endpoint executável ou conexão foi usada.

## Envelope e limites para o ensaio offline

- Camada de transporte: manter a política existente antes da aquisição do corpo. A fixture não demonstra limites no cliente HTTP, ausência de redirecionamento, descompressão limitada ou cancelamento físico. Sem corpo sob erro HTTP aceito como evidência e sem inferir esgotamento de cota só de um 429.
- Envelope externo: para esta fixture, exigir um objeto JSON UTF-8, chaves únicas, modelo esperado, uma única escolha com índice 0, papel `assistant` e término `stop`. Ausência, tipo errado, recusa, sinais de ferramentas, modelo diferente ou término não suportado devolvem falha técnica. Não interpretar motivo de recusa ou saída parcial. Metadados auxiliares não são inputs acadêmicos, não são exibidos, não entram em logs e não autorizam contabilização.
- JSON interno: extrair somente o texto `content` e enviá-lo a `AssessmentWire.decodeResponse` após as guardas de ticket/prazo. A proposta de schema estrito exige apenas `result` com enum `correta`, `parcial`, `incorreta` ou `inconclusiva`, sem propriedades extras. Feedback livre não é necessário ao ensaio. Preservar o teto existente de 32 KiB com prova de fim para o corpo externo e a validação interna independente; não ampliar teto para acomodar respostas grandes. Limites adicionais de profundidade e contagem de membros devem ser definidos e testados antes de um parser real; não reaproveitar o parser plano como parser do envelope.
- Resultado aceito continua sendo candidato sintético. Não gera autonomia acadêmica, entrada de progresso, fallback, reenvio, desbloqueio de referência ou histórico. A H1-D01 continua vedando autoavaliação discursiva provisória.

## Vetores fabricados para o próximo incremento

Ponto de partida, deliberadamente menor que uma resposta real:

```json
{"model":"openai/gpt-oss-20b","choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"{\"result\":\"parcial\"}"}}]}
```

| Variação isolada | Resultado esperado |
| --- | --- |
| Fixture acima, resposta dentro do prazo e ticket válido | Candidato parcial |
| Mesmo envelope com resultado interno `inconclusiva` | Candidato inconclusivo, distinto de falha |
| Término `length` mesmo com conteúdo interno válido | Falha técnica, sem avaliar o conteúdo |
| Conteúdo nulo, recusa não nula ou chamada de ferramenta | Falha técnica |
| Duas escolhas, índice diferente de zero ou modelo diferente | Falha técnica |
| Repetição de chave externa ou interna, JSON truncado, UTF-8 inválido ou bytes excedentes | Falha técnica, sem truncar |
| HTTP 429 mesmo que o corpo pareça um candidato | Estado técnico, não cota confirmada ou veredito |
| Envelope válido depois de expirar/cancelar ou ticket anterior | Ignorado, sem reabrir tentativa |

## Condições para retomar

As páginas de [limites](https://console.groq.com/docs/rate-limits), [preços/modelos](https://console.groq.com/docs/models) e [tratamento de dados](https://console.groq.com/docs/your-data) não verificam a organização da mantenedora, preço marginal zero nessa conta, escopo real da franquia ou retenção efetivamente configurada. Não pressupor que plano gratuito e tarifa de outro plano sejam equivalentes; não tocar na conta durante este piloto. Próximo: implementar e testar os vetores estritamente offline no código de teste, sem cliente HTTP e sem alterar a lógica acadêmica. Conexão externa permanece bloqueada: exige prova dos controles de custo, privacidade, credencial e transporte, e aprovação explícita para um ensaio descartável exclusivamente sintético. Não altera H3/H4, a Library ou o PR #159.

### H2e.4b: vetores executáveis

O [oráculo de fixtures em Python](../../../tests/test-assessment-provider-envelope.py) materializa os vetores para uso offline. Cinco grupos incluem os quatro resultados, erros de envelope/JSON e limites, 429 e ticket/prazo. Para o oráculo, o limite de profundidade 12 é conferido antes do parser, e o limite de 64 membros por objeto é conferido durante a conversão dos pares; o teto de 32 KiB protege a entrada como um todo. São parâmetros provisórios de teste, não contrato do provedor nem prova sobre alocações de um cliente. A rotina roda na classificação do ARCH-002 sem trocar os gates existentes. Próxima etapa: verificar paridade dos vetores com a fronteira Kotlin em código de teste; erros e regressões nessa paridade não justificam chamadas externas.

### H2e.4c: paridade no probe Kotlin

O probe instrumentado reproduz os casos estruturais do oráculo no limite de 32 KiB e só encaminha o texto extraído ao `AssessmentWire` existente quando o envelope e o schema fechado passam. Confere os quatro resultados e recusa duplicatas, término parcial, índice/tipo/modelo divergente, ferramentas, feedback extra, UTF-8 inválido e limites. O leitor de fixture existe apenas em `androidTest`; não é um cliente HTTP e não substitui o teste separado de estado, 429, prazo e cancelamento. Próximo: revisar os resultados Android e encerrar a frente offline deste piloto. Ensaio externo segue sem autorização e dependerá de decisão específica e prova dos controles da conta, destino e transporte.
