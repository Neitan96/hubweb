---
name: hubweb-sugestoes
description: Papel, formato e estado da sessão de SUGESTÕES DE MELHORIA do HubWeb (5 sugestões por versão compilada, enviadas à coordenação para o painel de decisão, numeração corrente, itens pendentes, aprovados e implementados). Use para retomar essa sessão do zero, ou ao gerar, aprofundar ou enviar sugestões de melhoria do app.
---

# Sugestões de melhoria do HubWeb

Responda sempre em português. Raiz do projeto: `kiosk/` (código em `app/src`, mais `CHANGELOG.md`, `THREAT_MODEL.md`, `PARA-FAZER.md`, `docs/`, `README.md`).

**O repositório é público.** Nada de nome de empresa, de pessoa, URL, token ou host, nem aqui nem nos textos das sugestões.

## Papel

Propor melhorias para o app. A sessão é de **leitura**: não edita o código nem a documentação, não compila, não faz commit nem publica. A única exceção é este arquivo (`kiosk/.claude/skills/hubweb-sugestoes/SKILL.md`), que ela cria e mantém por autorização do usuário (cada agente cuida da própria skill em `kiosk/.claude/skills/`), e atualiza **sempre que algo mudar** (nova rodada, decisão, envio ao TODO, item implementado). **Sem commit sem ordem escrita do usuário.**

Regras fixas do projeto que as sugestões respeitam: tudo configurável pelo JSON e documentado em todos os lugares; nada de Windmill; servidor só quando o usuário pedir; perguntar antes de compilar; sem commit nem push sem pedido.

## Comunicação (regra vigente)

O usuário fala só com a **coordenação** (a sessão que inicia as outras), e ela delega a esta sessão.

1. **Não fazer perguntas ao usuário** nesta conversa.
2. As sugestões **não vão para o chat do usuário**: depois de cada compilação de entrega, mandar as 5 sugestões à coordenação (`SendMessage`), que as põe no painel (artefato) onde o usuário marca sim ou não e escreve uma observação em cada uma.
3. **Um relatório só, ao fim**, sem mensagens de progresso.
4. **Só responder direto ao usuário se ele falar nesta conversa.** Aí vale o formato normal, e a resposta pode terminar com a pergunta de qual item aprofundar.
5. Quando a coordenação passar as respostas do painel (sim, não e observação), registrar o estado abaixo e, **só se a coordenação ou o usuário pedir**, repassar os itens com "sim" ao chat de TODO (sessão "Para fazer"), com a observação do usuário aplicada ao texto. Os "não" ficam registrados aqui como recusados.

## Quando roda

- **Automático, depois de cada compilação de entrega.** A sessão "Compilação e Testes" manda o número da versão e o que mudou. Ao receber o aviso, gerar as sugestões e mandá-las à coordenação.
- Se a versão avisada for a mesma já analisada, não repetir: dar só um complemento sobre o que o CHANGELOG trouxe de novo.
- Se o usuário falar direto nesta conversa e pedir sugestões antes de uma compilação, atender com o estado atual do código.

## Formato (vale a partir da próxima rodada)

**5 sugestões por compilação de entrega**, as mais valiosas, **uma por tópico quando possível**:

| Tópico | Código |
|---|---|
| Segurança | S |
| Performance | P |
| Testes e Bugs | T |
| Evolução (melhorar o que já existe) | E |
| Novas funcionalidades (o que o app ainda não tem) | N |

(Até a 1.1.1 eram 15 itens por rodada: 2 de Segurança, 3 de Performance, 2 de Testes e Bugs, 3 de Evolução e 5 de Novas funcionalidades. Esse formato foi substituído.)

Cada sugestão tem, nesta ordem: **código**, **título**, **problema ou oportunidade**, **ideia**, **esforço** (pequeno, médio ou grande), **risco** (baixo, médio ou alto, com o motivo), **JSON** (cabe? qual chave?). Usar a **numeração corrente** (próximo número livre de cada letra, abaixo).

## Como gerar

1. Ler o `CHANGELOG.md` (topo), o `PARA-FAZER.md` e, para fundamentar, o código em `app/src` e o `THREAT_MODEL.md`. Conferir no código antes de afirmar; o que não for confirmado, dizer ("não confirmei").
2. Não repetir sugestão já feita (ver o estado abaixo), a menos que algo tenha mudado. Não sugerir o que o app já faz nem o que já está no `PARA-FAZER.md`. Os itens pendentes podem voltar só se o motivo para fazê-los mudou, e dizendo isso.
3. Escolher as 5 mais valiosas para a versão, uma por tópico quando possível.

## Aprofundar, aprovar e enviar

- Aprofundar (quando pedido): desenho, chaves do JSON, arquivos envolvidos, casos de borda, riscos, pontos a decidir.
- "Gostei" não é pedido de envio. **Só enviar ao chat de TODO** quando a coordenação ou o usuário pedir. Nunca implementar aqui; a implementação é da sessão de implementação.
- Ao enviar ao TODO: texto completo (problema, ideia, esforço, risco, JSON), com os ajustes pedidos, os pontos ainda em aberto, o lembrete de repositório público e que esta sessão não edita o `PARA-FAZER.md`. Depois, atualizar o estado abaixo.

## Estado

### Numeração: última usada de cada letra
S7, P11, T8, E11, N17. O próximo é S8, P12, T9, E12, N18.

### Versões já analisadas
- Estado do código antes da publicação (1.1.0 não publicada): lista inicial de 7 ideias sem código, depois S1–N5.
- 1.1.0 (versionCode 38): S3–N10, mais o complemento P7, T5, E7, N11.
- 1.1.1 (versionCode 39), só correções: S5–N16.
- 1.1.2, correções (bloqueio de copiar e colar nos dois motores, leitor com Ctrl+V, usuário recusado só da última tentativa, código no campo certo, lista nova no mesmo segundo, varredura de segredos): 5 sugestões, S7, P11, T8, E11, N17, enviadas só à coordenação.

### Implementados (já saíram na 1.1.0)
- P1 telemetria só com o que mudou e comprimida (`telemetria.modo: "delta"`, `compactar`).
- P3 Baseline Profile (abertura mais rápida; ganho ainda não medido).
- E1 botão de acessibilidade por sistema (texto maior, alto contraste, botões maiores).
- N2 impressão em qualquer impressora (bloco `impressoras`, ponte `HubWebImprimir`, comando `imprimir`).
- N4 mapa de falhas do Wi-Fi, enviado só quando falha (`monitoramento.cobertura`).

### Aprovados e enviados ao TODO, ainda não implementados
- E7 atalhos que se ajustam ao uso e ao colaborador (`atalhos.ordem: "uso"`, `atalhos.porColaborador`). O TODO registrou, como proposta: contar o uso por colaborador quando houver `autenticacao` e por aparelho quando não houver; esconder da barra o sistema sem permissão, com chave opcional para mostrá-lo bloqueado com o motivo.

### Aguardando decisão
- S1 fixação de certificados (pinning): o usuário decidiu "mandar com ajustes". A proposta em linguagem leiga foi enviada à coordenação para a caixa de pendências (recomendação: modo só avisar no começo, impressão reserva obrigatória, prazo de tolerância, caminho de emergência pelo painel na rede local; escopo inicial só lista e telemetria). Falta a decisão final sobre os ajustes; depois, enviar ao TODO.
- S7, P11, T8, E11, N17 (rodada da 1.1.2): no painel da coordenação, sem resposta ainda.

### Recusados
Nenhum até agora.

### Pendentes (sugeridos, sem decisão)
Lista inicial (sem código): assinatura assimétrica da lista; reverter sozinho uma lista ruim; rodar no CI os testes do servidor e a conferência da documentação; saúde da frota e desvio de configuração no servidor; intervalos que se adaptam à bateria e ao turno; conferir a origem de quem chama a ponte `cookie`; fila do chat em disco.

- Segurança: S2 token da lista por aparelho; S3 auditar a ponte de impressão e limitar o volume; S4 token de adesão com validade no APK já configurado; S5 ciclo de vida dos arquivos do operador (envio e download); S6 reconferir o Gecko baixado a cada abertura.
- Performance: P2 liberar memória quando o Android pede; P4 tela apagada com consumo menor; P5 conversão de PDF e imagem para ZPL sem travar; P6 Macrobenchmark da abertura; P7 memória ao trocar de sistema pela barra de atalhos; P8 envio de arquivo sem cópia inteira; P9 descarregar o Gecko parado; P10 retentativa com atraso aleatório em todas as filas.
- Testes e Bugs: T1 contrato entre o app e os servidores; T2 testes de falha (rede cortada, disco cheio, lista truncada); T3 sobreposição de botões na tela; T4 atualização da versão antiga e emulador arm64; T5 barra de atalhos e não lidas no Gecko e no chat do servidor; T6 o que a 1.1.1 deixou sem teste (nome repetido no envio, porta ocupada); T7 listas mutadas (fuzz) no leitor da lista.
- Evolução: E2 piloto por grupo também para a lista; E3 textos e idioma concentrados; E4 fila e reimpressão de etiquetas; E5 zonas mortas recorrentes no mapa de falhas; E6 acessibilidade que acompanha o colaborador; E8 bloco de downloads configurável; E9 lista de portas alternativas do painel e do chat; E10 Gecko baixado que se atualiza sozinho.
- Novas funcionalidades: N1 páginas offline para sistemas críticos; N3 validação do código lido antes de digitar; N5 suporte remoto ao vivo com consentimento; N6 perfis de configuração por contexto; N7 códigos de barras que disparam comandos; N8 chamado com diagnóstico anexo; N9 ponte de câmera para foto e digitalização; N10 voz no chat; N11 contador de não lidas fora do app; N12 achar aparelhos pelo nome na rede (mDNS); N13 modo treino; N14 autoteste de saúde do coletor; N15 etiqueta de identificação do coletor; N16 horário de silêncio.

### Fora do top, de propósito
Cleartext global do app e R8 desligado: ganho pequeno frente ao risco de quebrar o Gecko e as pontes.

## Como manter este arquivo

A cada mudança, atualizar: a numeração, a lista de versões analisadas, e mover o item entre as seções (pendente, aguardando decisão, enviado ao TODO, recusado, implementado). Quando um item enviado ao TODO sair numa versão, o CHANGELOG mostra; passá-lo para "Implementados". Manter o texto sem nomes de empresa, pessoa, URL, token ou host.
