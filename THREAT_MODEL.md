# Modelo de ameaças do HubWeb

Método: STRIDE mapeado para OWASP MASVS v2, com a classificação de risco da NowSecure. Baseado na leitura do manifesto e dos pontos de segurança do código na versão 1.0.35, revisto na 1.0.36 e na 1.1.0 (não foi feito teste dinâmico nem em aparelho). O que não pude confirmar está dito no próprio item.

## 1. Perfil do app

| Item | Valor |
|---|---|
| Plataforma | Android (minSdk 26), Kotlin e Compose; motor WebView ou GeckoView |
| Arquitetura | Cliente que baixa uma lista JSON remota e abre os sistemas web da empresa; sem servidor próprio |
| Implantação | Coletores e tablets da empresa, em modo quiosque; o app pode ser device owner |
| Sensibilidade | **Nível 2 (dados pessoais)**, com tendência a 3 onde há token e login de colaborador: matrícula, crachá, localização, sessões dos sistemas |
| Integrações | GitHub (atualização), servidor da lista, telemetria, eventos, uso e chat (todos definidos pela lista), Urmobo MDM |
| SDKs de terceiros | GeckoView, WorkManager, leitor de código por câmera. Sem anúncios nem análise de terceiros |
| IPC | Uma Activity exportada (launcher); receivers exportados só do admin do dispositivo; sem content provider nem deep link |
| Recursos | Câmera, localização, rede, instalação de pacotes, servidor HTTP na rede local (chat) |

## 2. Diagrama e fronteiras de confiança

```
 [Servidor da lista] --HTTPS (+HMAC opcional)--> [HubWeb] --WebView/Gecko--> [Sistemas web da empresa]
 [Releases GitHub]   --HTTPS + SHA-256 + assinatura APK--> [HubWeb]
 [HubWeb] --HTTPS--> [Telemetria / eventos / uso / retorno de notificação]
 [Servidor da telemetria] --resposta: avisos e, se liberado, comandos--> [HubWeb]
 [Aparelho configurado] --APK com a configuração--> [Outro aparelho]
 [Navegador na rede local] --HTTP :porta (senha opcional)--> [Chat local no HubWeb]
 [Navegador ou script na rede local] --HTTP(S) :8780 (usuário ou token)--> [Gerência no HubWeb]
 [HubWeb] --HTTPS--> [Webhooks]
 [Colaborador] --crachá / teclado / câmera--> [HubWeb] --> [Sistemas]
 [Urmobo MDM] <--broadcast--> [HubWeb]
```

Fronteiras: (A) lista remota para o app; (B) app para páginas web (pontes JavaScript); (C) rede local para o chat; (D) app para GitHub (instalação); (E) aparelho para quem o segura (leitura física, Configurações); (F) app para outros apps (Urmobo, instalador).

## 3. Ativos

1. **Controle da lista:** quem a altera comanda o parque inteiro (URLs, comandos remotos, instalação de versão). Com `telemetria.resposta.comandos` ligado, o servidor da telemetria também comanda os aparelhos.
2. **Sessões dos sistemas:** cookies e `localStorage` no aparelho.
3. **Token e URL da empresa:** guardados em preferências do app.
4. **Identidade do colaborador** e variáveis capturadas (login, token da autenticação).
5. **Localização, rede e inventário** na telemetria.
6. **Chave de assinatura** do APK e `empresa.properties` (fora do repositório).
7. **Senha das Configurações** (hash) e código de acesso por leitor.

## 4. Catálogo de ameaças

Risco = probabilidade × impacto. Mitigações existentes foram confirmadas no código lido.

| # | STRIDE | Ameaça | Prob. | Impacto | Risco | MASVS | Mitigação existente | Recomendação |
|---|---|---|---|---|---|---|---|---|
| T1 | Spoofing, Tampering | Lista adulterada (servidor ou rede comprometidos) manda abrir site malicioso, executar comandos ou instalar versão | Média | **Crítico** | **Alto** | NETWORK, AUTH | HTTPS; **assinatura HMAC-SHA256 da lista quando há chave configurada** (`ConfigRepo`); filtro de endereços por item | Tornar a assinatura obrigatória nas implantações da empresa; avisar nas Configurações quando a chave não está definida; estudar assinatura assimétrica (a chave HMAC no aparelho pode ser extraída) |
| T2 | Tampering | APK da atualização trocado | Baixa | Crítico | Médio | CODE, NETWORK | Só `github.com/Neitan96/hubweb`, HTTPS, SHA-256 do arquivo, mesmo pacote e `versionCode` maior; o Android exige a mesma assinatura | Manter a chave de assinatura fora de qualquer máquina compartilhada; proteger a conta e a tag do GitHub (2FA, tag protegida) |
| T3 | Info. Disclosure | Cookies e `localStorage` lidos por outro app ou por backup | Baixa | Média | Baixo | STORAGE | `allowBackup="false"`; dados no sandbox do app | Em aparelho com root ou sem criptografia de disco, o risco sobe: usar `seguranca.integridade` |
| T4 | Info. Disclosure | Token e URL da empresa em `SharedPreferences` em texto | Média | Média | Médio | STORAGE, CRYPTO | Sandbox do Android; valores `envio: local` não vão para telemetria nem chat | Guardar token no Android Keystore (EncryptedSharedPreferences ou equivalente); confirmado: `Prefs.token` e `configUrl` ficam em `SharedPreferences` comum, em texto |
| T5 | Info. Disclosure | Chat local na rede: acesso sem senha (permitido por configuração) ou força bruta | Média | Média | Médio | AUTH, NETWORK | Só endereços da rede local; limite de tentativas por origem com bloqueio; sessão aleatória de 24 bytes; senha opcional e CORS por lista de origens | Senha vazia deve ser exceção e sair avisada nas Configurações; tráfego em HTTP simples na rede local: documentar o risco de interceptação |
| T6 | Spoofing | Página qualquer fala com as pontes JavaScript (`HubWebUser`, `HubWebUso`) | Média | Média | Médio | PLATFORM | `UserBridge` valida o endereço (`allowed(href)`) antes de aceitar valores; `HubWebUso` só aceita um número limitado de 1 a 1000 | Manter o filtro em todo método novo da ponte; o método `cookie` (devolve cookie, inclusive HttpOnly) confere o endereço **pedido**, mas não de qual página ou iframe veio a chamada: um iframe de outro site dentro do sistema poderia pedir o cookie de um endereço permitido. Validar também a origem do chamador |
| T7 | Info. Disclosure | Tráfego em HTTP puro (`usesCleartextTraffic="true"` no nível do app) | Baixa | Média | Baixo | NETWORK | Cada item decide `permitirHttp` (padrão `false`); o app bloqueia o resto; `MIXED_CONTENT_NEVER_ALLOW`; erro de certificado sempre cancelado | Reavaliar a flag global: usar `networkSecurityConfig` com exceções só por domínio da lista, para o Android também bloquear |
| T8 | Info. Disclosure | Telemetria leva localização e inventário; destino definido pela lista | Média | Média | Médio | PRIVACY, NETWORK | HTTPS obrigatório (`https://` exigido); `excluir` de blocos; `localizacao: false` | Se a lista for adulterada (T1), o destino da telemetria muda: a assinatura da lista é a defesa principal |
| T9 | Tampering | Aparelho com root, depuração USB, emulador, APK reempacotado | Média | Alta | Médio | RESILIENCE | `seguranca.integridade` (root, emulador, depuração, assinatura) com ação configurável | Em implantação da empresa, ligar `assinatura` e `root`; o app não usa ofuscação (R8 desligado): aceitar, pois o código é público |
| T10 | Elev. de privilégio | Pessoa com o aparelho em mãos abre as Configurações ou sai do quiosque | Média | Alta | Alto | AUTH, PLATFORM | Senha com limite de tentativas e bloqueio; modo quiosque (device owner); código por leitor com hash | Senha guardada como SHA-256 simples, sem sal (`sha256Hex`): um hash vazado cai em segundos; usar PBKDF2 ou salt por aparelho. O código por leitor tem o mesmo ponto |
| T11 | Repudiation | Falta de rastro de quem fez o quê | Baixa | Baixa | Baixo | CODE | Histórico local, eventos de login e comandos | Enviar o histórico quando houver falha de segurança (`falhaAtualizacao` e eventos já ajudam) |
| T12 | Negação de serviço | Lista enorme, valor excessivo, muitas variáveis ou conexões no chat | Média | Baixa | Baixo | CODE | Limites de variáveis e tamanhos; pool de 4 atendentes com fila de 32; faixas com `coerceIn` | Limitar o tamanho do corpo da lista baixada (não confirmei se já há limite) |
| T13 | Info. Disclosure | `Log.d("HubWebKeys")` registra as teclas pressionadas (`MainActivity`) | Baixa | Média | Baixo | STORAGE | Confirmado: só roda com `BuildConfig.DEBUG` (não vai no release) | Nenhuma para o release; não distribuir builds de depuração, pois as teclas incluem o código do crachá |
| T14 | Info. Disclosure | `serial.txt` em Documentos (Android 9 ou menor) legível por outros apps | Baixa | Baixa | Baixo | STORAGE | Só com permissão e só até a API 28 | Aceitável; documentar |
| T15 | Spoofing | Receiver do admin do dispositivo exportado | Baixa | Média | Baixo | PLATFORM | Protegido por `BIND_DEVICE_ADMIN` | Nenhuma |
| T16 | Spoofing, Elev. de privilégio | Alguém na rede entra na gerência e comanda o aparelho | Média | **Crítico** | **Alto** | AUTH, NETWORK | Desligada por padrão; usuário e senha com perfis; TOTP opcional; bloqueio por tentativas (não zerado por outra conta); sessão presa ao endereço; `ipsPermitidos`; auditoria | Ligar `https`, `ipsPermitidos` e `totp.painel`; preferir `ligarPorMinutos` |
| T17 | Info. Disclosure | Senha, token ou configuração da gerência lidos na rede | Baixa | Alta | Médio | NETWORK | HTTPS por padrão, com certificado do aparelho (TLS 1.2+), sem queda para HTTP | Não usar `https: false`; conferir o SHA-256 do certificado |
| T18 | Tampering | Administrador da gerência contorna a assinatura da lista (modo Local) | Baixa | Alta | Médio | AUTH | Só o perfil administrador; aviso no painel; auditoria | Poucos administradores |
| T19 | Info. Disclosure | Segredos do JSON (tokens, `totp.segredo`) lidos do armazenamento do app | Baixa | Média | Baixo | STORAGE | Lista em vigor e versões anteriores cifradas (AES-256-GCM, chave guardada pelo Keystore); sandbox; `allowBackup=false` | Sem Keystore (aparelho com defeito) o texto fica em claro |
| T20 | Info. Disclosure | Valores injetados (cookies, `localStorage`) sobram para o próximo colaborador ou vão a outro site | Baixa | Alta | Médio | STORAGE, PLATFORM | Só na memória; apagados na saída; domínio conferido; script só no site certo | Testar em aparelho com WebView e Gecko |
| T21 | Tampering | CSS ou script próprio nas páginas do chat e da gerência | Baixa | Alta | Médio | CODE | CSP com número sorteado; script desligado por padrão e só por https | Não usar script de terceiros |
| T22 | Spoofing | API do servidor do chat manda mensagem a todos os coletores | Baixa | Média | Baixo | AUTH | Desligada sem `TOKEN_API`; 24+ caracteres; bloqueio por tentativas | Um token só para isso, guardado fora da lista |
| T23 | Elev. de privilégio | Falhas conhecidas de um motor Gecko antigo | Baixa | Alta | Médio | CODE | GeckoView 162 (18/12/2026); `urlPermitida` limita os sites | Atualizar a cada poucas versões: sai uma por mês |
| T24 | Tampering | Motor Gecko baixado à parte (código nativo) trocado no caminho, no servidor alternativo ou no aparelho | Baixa | **Crítico** | Médio | CODE, NETWORK | Só o arquivo com o SHA-256 gravado no APK (conferido também na compilação) ou, na versão pedida em `atualizacao.gecko.versao`, o que o site da Mozilla publica (HTTPS, sem redirecionamento; a lista e o espelho `url` nunca informam o SHA-256; só a mesma versão principal, igual ou mais nova, e volta à do APK se não abrir duas vezes). Nesse caso a confiança passa a ser no site da Mozilla; nada é usado antes da conferência; pasta privada do app; arquivos só de leitura | Com root, os arquivos podem ser trocados depois de instalados: usar `seguranca.integridade` |
| T25 | Spoofing, Elev. de privilégio | Quem controla o servidor da telemetria manda comandos na resposta (`telemetria.resposta.comandos`) | Baixa | Alta | Médio | AUTH, NETWORK | Desligado por padrão e ligado só pela lista; HTTPS obrigatório; com `true`, ficam de fora os comandos que mexem na configuração ou nas travas; cada `id` roda uma vez; até 20 por resposta e 256 KB; recusas viram evento `comando` | **A assinatura da lista não cobre estes comandos.** Preferir a lista de tipos a `true`; proteger o servidor da telemetria como o da lista |
| T26 | Info. Disclosure, Tampering | APK já configurado leva token, chave de assinatura ou o JSON do modo Local; o bloco de configuração pode ser trocado sem quebrar a assinatura | Média | Alta | Médio | STORAGE, CODE | Gerar exige as Configurações ou o perfil administrador; token e chave só se marcados; `seguranca.gerarApk` (`semToken`, `bloquear`; valor errado bloqueia); o outro aparelho mostra o endereço, pergunta antes e só aceita se não tiver configuração | Usar `semToken` ou `bloquear` na empresa; tratar o arquivo como segredo; no modo Local as senhas e os tokens do JSON vão junto mesmo sem a opção do token |
| T27 | Info. Disclosure | Localizar pelo painel, tela apagada e telemetria em segundo plano acompanham a posição e o estado do aparelho, inclusive com ele parado | Média | Média | Médio | PRIVACY, AUTH | Gerência desligada por padrão; localizar exige perfil operador e fica na auditoria; `gerencia.localizar.posicao` e `telemetria.localizacao` desligam a posição; tela apagada e segundo plano desligados por padrão; o envio agendado não leva posição, usuários nem variáveis | Avisar os colaboradores (LGPD); limitar `telaApagadaHorarios` à jornada |
| T28 | Spoofing | Notificação (`notificar`) com texto enganoso pede ao colaborador uma resposta, como uma senha | Baixa | Média | Baixo | PLATFORM, AUTH | Só chega por quem já comanda o aparelho (lista, rotinas, gerência, API); a resposta volta apenas no resultado do comando | Orientar os colaboradores a não digitar senha em notificação |
| T29 | Spoofing, Info. Disclosure | Página usa a ponte de impressão para mandar dados a um endereço da rede, ou o conteúdo é lido no caminho | Baixa | Média | Baixo | PLATFORM, NETWORK | A ponte só existe com `imprimir` na lista; a página escolhe o `id`, nunca o endereço; origem conferida com `urlPermitida`; limites de tamanho, páginas e cópias; por padrão, 60 pedidos por minuto e 100 cópias por sistema (`impressoras.limites`, `imprimirLimites`), que não contam a quantidade escrita dentro de um comando ZPL ou parecido | A porta 9100 e o Bluetooth clássico não têm criptografia própria do app: não imprimir dado sensível em rede aberta |
| T30 | Info. Disclosure | Histórico de posições das falhas do Wi-Fi, no aparelho e no servidor | Média | Média | Médio | PRIVACY, STORAGE | Desligado sem o bloco; fila cifrada no aparelho e apagada ao tirar o bloco; no servidor, 90 dias (`COBERTURA_DIAS`), acesso por perfil e auditoria | Avisar os colaboradores (LGPD); proteger o volume do servidor |
| T31 | Info. Disclosure | `MAPA_URL` mostra a um terceiro a região consultada no mapa | Média | Baixa | Baixo | PRIVACY | Vazio por padrão; só `https` | Usar serviço de mapas confiável ou deixar sem |
| T32 | Info. Disclosure | Cópia do arquivo enviado por uma página no Gecko fica no cache do app até ser apagada | Baixa | Média | Baixo | STORAGE | Cache privado do app; só aceita `content://`; apagada quando o motor inicia e, com mais de 24 h, no envio seguinte | Em aparelho compartilhado com documentos sensíveis, lembrar que a cópia pode durar até o próximo uso do motor |
| T33 | Info. Disclosure | Copiar e colar tira dados de um sistema para outro | Média | Média | Médio | PLATFORM, STORAGE | `permitirCopiarColar: false` (padrão) bloqueia no WebView e no Gecko. Um objeto libera só copiar, só colar ou só certos campos; no Gecko, com `campos`, o menu do teclado segue bloqueado. No WebView o bloqueio vale também nos iframes. `seguranca.limparAreaTransferencia` esvazia o que ficou copiado. Não impede a área de transferência do teclado da tela nem um botão "copiar" da própria página, nem Ctrl+V de teclado físico ou leitor (traz para o sistema um texto copiado em outro aplicativo; mantido por decisão do projeto, já confirmada), e não impede foto ou captura da tela. No Gecko, conferido à mão só no emulador | Para dado sensível, usar também `bloquearCaptura`; contra foto, só controle físico |
| T34 | Spoofing, Tampering | Outro app do aparelho manda o broadcast do `leitor.intent` e digita um código no sistema, na identificação ou no crachá | Média | Média | Médio | PLATFORM, AUTH | Desligado sem o bloco; só com o app na tela; ação própria (as do Android não valem); texto limitado e sem caracteres de controle; `permissao` restringe quem envia | Sem `permissao`, qualquer app instalado pode enviar. Controlar o que se instala no aparelho |
| T35 | Info. Disclosure | Arquivos baixados de um sistema ficam no aparelho e são lidos pela próxima pessoa ou por outro app | Média | Média | Médio | STORAGE, PRIVACY | `permitirDownload` desligado por padrão; `downloads` pode guardar na pasta do app, apagar por prazo ou na saída; APK nunca abre sozinho | Sem o bloco, o arquivo vai para Downloads e fica. Com documento sensível: `destino: "app"` e `apagarAoSair` |
| T36 | Elev. de privilégio | `atalhos.porColaborador` é tomado por controle de acesso, e o sistema segue aberto a quem não devia | Média | Média | Médio | AUTH | Documentado: só muda a barra de atalhos; o hub mostra tudo | Controlar o acesso no próprio sistema (ou `autenticar`, que só exige identificação) |

## 5. Superfície de ataque, em ordem de prioridade

1. A lista remota (T1, T8) e, com os comandos na resposta ligados, o servidor da telemetria (T25): são os pontos de maior efeito.
2. A gerência na rede, quando ligada (T16, T17).
2. As senhas e o código de acesso (T10).
3. O chat na rede local (T5).
4. Armazenamento de token e URL da empresa (T4).
5. As pontes JavaScript nas páginas (T6).
6. A cadeia de atualização (T2).

## 6. Requisitos de segurança (nível 2, mais o que o contexto exige)

- Obrigatórios: NETWORK-1, CODE-3, CODE-4, STORAGE-1, STORAGE-2, CRYPTO-1, CRYPTO-2, AUTH-1, AUTH-2, PLATFORM-1, PLATFORM-2, PRIVACY-1, PRIVACY-3.
- Recomendados para a empresa por causa de T1 e T10: AUTH-3, NETWORK-2, RESILIENCE-1 a RESILIENCE-3.

## 7. Plano de testes (MASTG), por prioridade

1. **Lista adulterada:** servir uma lista sem assinatura e com assinatura errada, com a chave configurada; confirmar a recusa.
2. **Chat local:** tentar 20 senhas erradas seguidas, outro dispositivo da mesma rede, origem não permitida no CORS.
3. **Pontes JavaScript:** de uma página fora da lista, chamar `HubWebUser.report`, `permitido` e o método de cookie; confirmar que nada é aceito.
4. **Armazenamento:** em aparelho com root de teste, procurar token e URL em `shared_prefs`; conferir o `logcat` por teclas e tokens.
5. **Senhas:** extrair o hash e medir quanto leva para quebrar.
6. **Atualização:** servir APK com SHA-256 errado, com outro pacote e com `versionCode` menor.
7. **Quiosque:** tentar sair do app por gestos, botão Voltar e leitor de código.

## 8. Risco residual

- **Aparelho em mãos de quem tem acesso físico e root:** o app não consegue se proteger totalmente. Aceito, com `integridade` e criptografia de disco.
- **Chave HMAC dentro do aparelho:** quem extrai a chave de um aparelho consegue assinar listas. Aceito enquanto a lista for por empresa e a chave trocável.
- **Chat local em HTTP:** quem está na mesma rede pode ler. Aceito para uso interno, com senha.
- **Código aberto:** o app é público; a segurança não pode depender de segredo no código.

## 9. Revisão da 1.0.36

Corrigido durante a revisão:

- Quem tinha uma conta na gerência zerava a contagem de erros e podia adivinhar a senha de outra (T16).
- Trocar a URL da lista pelo painel levava o token guardado para o servidor novo (T16).
- Corpo de pedido enviado a conta-gotas prendia os atendentes do chat e da gerência (T12).
- A captura de tela mostrava as Configurações abertas (T16).
- Variável preenchida pela autenticação e injetada num sistema não era apagada na saída (T20).
- O token do MDM ficava em texto nas preferências (T4).
- O HTTPS da gerência aceitava TLS antigo nos Androids antigos (T17).

- O HTTPS da gerência passou a ser o padrão (T17), o JSON guardado passou a ser cifrado (T19) e o Gecko foi da 139 para a 162, com o mínimo no Android 8 (T23).

Em aberto: PBKDF2 com 120 mil iterações (a OWASP recomenda 600 mil, mas a entrada ficaria cerca de 5 vezes mais lenta) e nenhum teste em aparelho.

## 10. Revisão da 1.1.0

Entraram no catálogo os comandos na resposta da telemetria (T25), o APK já configurado (T26), a localização com a tela apagada e em segundo plano (T27) as notificações com resposta (T28), a impressão (T29), o mapa de falhas do Wi-Fi (T30) e o servidor de mapas (T31). Feita pela documentação e pelo código, sem teste em aparelho.

## 11. Achados da 1.0.35 (resumo)

1. **Alta:** tornar a assinatura da lista obrigatória na implantação da empresa e avisar quando ela estiver desligada (T1).
2. **Alta:** trocar o hash simples das senhas por PBKDF2 ou salt (T10).
3. **Média:** guardar o token no Keystore (T4).
4. **Média:** validar a origem de quem chama o método `cookie` da ponte `HubWebUser` (T6).
5. **Baixa:** trocar o cleartext global por regra por domínio (T7); não distribuir build de depuração (T13).
