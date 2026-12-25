# Para fazer

Ideias e pendências do HubWeb que ainda não foram implementadas. O que já saiu fica no `CHANGELOG.md`.

Esta lista guarda funcionalidades futuras e os itens aprovados no painel de sugestões, inclusive os de teste e medição. Ordem sugerida de prioridade, de cima para baixo. O código antes do título é o do painel.

## E7 · Atalhos que se ajustam ao uso e ao colaborador

Evolução da barra de atalhos. Hoje os atalhos (`sistemas.atalhos` e `atalhos` no item) são fixos por lista; o operador usa poucos sistemas e o botão "Mais sistemas" esconde o resto.

- `atalhos.ordem: "uso"`: os sistemas mais abertos vêm primeiro na barra (a contagem de aberturas fica guardada no aparelho).
- `atalhos.porColaborador`: mostra só os sistemas que o colaborador identificado (`autenticacao`) pode usar; sem identificação, vale a lista completa.
- A contagem de uso é por colaborador quando houver `autenticacao`, e por aparelho quando não houver.
- Sistema que o colaborador não pode usar fica escondido da barra; uma chave opcional permite mostrá-lo bloqueado com o motivo.
- Sem as chaves, o comportamento atual continua.
- Decidido: a permissão vale só na barra de atalhos; a tela inicial não bloqueia o acesso.
- Situação: código pronto, só aguarda teste.
- Esforço: pequeno a médio. Risco: baixo.

## S7 · Esvaziar a área de transferência depois do leitor

O código lido pelo leitor que cola fica na área de transferência até outro app ou o teclado da tela colar.

- Limpar depois de entregar à página, ao sair do sistema e ao trocar de colaborador.
- Chave sugerida: `seguranca.limparAreaTransferencia` (`aposLeitor`, `aoSair`, `aposSegundos`).
- Esforço: pequeno. Risco: baixo.

## S5 · Ciclo de vida dos arquivos do operador

As cópias de envio do Gecko já são apagadas quando o motor inicia e, com mais de 24 h, no envio seguinte. Falta cuidar da saída e dos arquivos baixados.

- Apagar ao sair as cópias de envio e os arquivos baixados.
- Retenção configurável pelo JSON.
- Esforço: pequeno a médio. Risco: baixo.

## S3 · Auditar a ponte de impressão e limitar o volume

A ponte já confere a origem da página, tem fila com tamanho máximo por impressora e limita páginas e tamanho do documento.

- Auditar o que a página consegue pedir pela ponte.
- Limite geral em `impressoras.limites` e, por cima dele, limite por sistema em `apps[].imprimirLimites`, podendo ser desativado.
- Padrão: 60 impressões por minuto e 100 cópias.
- Situação: código pronto, falta teste em tela.

## P10 · Retentativa com atraso aleatório em todas as filas

Quando a rede volta, os coletores tendem a subir as filas ao mesmo tempo.

- Toda fila de envio tenta de novo com um atraso sorteado.
- Esforço: pequeno a médio. Risco: baixo.

## P11 · Um único script de início por página

Hoje são cinco scripts injetados em cada documento e quadro (usuário, uso, copiar e colar, acessibilidade e impressão).

- Juntar em um pacote só.
- Medir o tempo de injeção.
- Esforço: médio. Risco: médio.

## P5 · Conversão de PDF e imagem para ZPL sem travar

A conversão já roda fora da tela principal, em uma fila por impressora, e avisa quando o documento não cabe na memória.

- Garantir que documento grande não trave o aparelho.

A decidir (proposta até haver decisão):

- O que ainda falta: medir com documentos grandes em um coletor antes de mudar o código.

## E11 · Copiar e colar por regra fina

Hoje `permitirCopiarColar` só libera ou bloqueia tudo no item.

- Aceitar também `{copiar, colar, campos: [seletores]}`, para liberar só colar em certos campos ou só copiar de certas áreas.
- A chave simples continua valendo.
- Esforço: pequeno a médio. Risco: baixo.

## N17 · Leitor por intent (DataWedge e parecidos)

Hoje o leitor precisa estar em modo teclado.

- Receber a leitura por intent, com ação e extra definidos na lista, e entregar ao campo em foco nos dois motores.
- Aceitar só intent do próprio aparelho.
- Chave sugerida: `leitor.intent` (`acao`, `extra`, `sufixo`).
- Esforço: médio. Risco: médio.

## E8 · Bloco de downloads configurável

- Definir no JSON o destino, a retenção e se o arquivo abre ao terminar.
- Evento de download.
- A retenção é a mesma do S5: fazer os dois juntos.
- Esforço: pequeno a médio. Risco: baixo.

## E9 · Portas alternativas para o painel e o chat

Hoje, com a porta ocupada, o app tenta a mesma porta de novo.

- Aceitar portas alternativas, usar a primeira livre e mostrar a porta real.
- Esforço: pequeno. Risco: baixo.

## P9 · Descarregar o Gecko quando está parado

Libera memória depois de um tempo sem uso.

- Tudo pelo JSON, com chave para ligar e desligar e para o tempo sem uso.
- Esforço: médio. Risco: médio.

## E10 · Gecko baixado que se atualiza sozinho

Hoje a versão do Gecko é fixa em cada APK.

- A lista diz a versão do Gecko, com rollout e volta atrás.
- Decidido: manter como está.
- Situação: código pronto, só aguarda teste.
- Esforço: médio. Risco: médio.

## N14 · Autoteste de saúde do coletor

- Conferir bateria, câmera, lanterna, som, GPS, Wi-Fi, leitor e toque.
- Esforço: médio. Risco: baixo.

## T6 · Testar o que a 1.1.1 deixou sem teste

- Envio de dois arquivos com o mesmo nome.
- Porta ocupada de verdade (hoje há só teste unitário da nova tentativa).
- Envio de formulário a um servidor de mentira.
- Esforço: pequeno. Risco: baixo.

## T4 · Teste de atualização 1.0.36 para 1.1.0 e emulador arm64

- Testar a atualização de um aparelho na 1.0.36 para a 1.1.0.
- Rodar os testes em um emulador arm64.

## P6 · Medir a abertura com Macrobenchmark

- Criar a medição do tempo de abertura do app.
