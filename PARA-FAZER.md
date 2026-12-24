# Para fazer

Ideias e pendências do HubWeb que ainda não foram implementadas. O que já saiu fica no `CHANGELOG.md`.

Esta lista guarda só funcionalidades futuras (compilar e testar em aparelho ficam de fora). Ordem sugerida de prioridade, de cima para baixo.

## Atalhos que se ajustam ao uso e ao colaborador

Evolução da barra de atalhos. Hoje os atalhos (`sistemas.atalhos` e `atalhos` no item) são fixos por lista; o operador usa poucos sistemas e o botão "Mais sistemas" esconde o resto.

- `atalhos.ordem: "uso"`: os sistemas mais abertos vêm primeiro na barra (a contagem de aberturas fica guardada no aparelho).
- `atalhos.porColaborador`: mostra só os sistemas que o colaborador identificado (`autenticacao`) pode usar; sem identificação, vale a lista completa.
- Sem as chaves, o comportamento atual continua.
- Esforço: pequeno a médio. Risco: baixo.

A decidir (proposta até haver decisão):

- Contagem de uso por colaborador quando houver `autenticacao`, e por aparelho quando não houver.
- Sistema que o colaborador não pode usar: escondido da barra, com chave opcional para mostrar bloqueado com o motivo.
