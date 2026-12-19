Feature: Depósitos y transferencias de ledger-service por el gateway (E15, BANK-121)
  Todo por /api/ledger/** (StripPrefix=2, BANK-120), contra el entorno local de infra/start-local.sh.
  Las cuentas 1 y 2 las siembra infra/seed-local.sh directo en la base de ledger-service: ese dominio
  todavía no tiene un endpoint para abrir cuentas (fuera del alcance de E15, solo depósitos y transferencias
  entre cuentas que ya existen). Tampoco hay noción de "mi cuenta" ni de roles (BANK-116): cualquier token
  válido puede operar cualquier cuenta. No borra ni reinicia nada: los montos son distintos en cada corrida
  y las aserciones comparan el saldo antes y después

  Background:
    * def anaToken = callonce read('login.feature') { username: 'ana', password: 'ana-local' }
    * def anaToken = anaToken.token
    * def cents = function(text) { return Math.round(parseFloat(text) * 100) }
    * def balanceOf = function(id) { return karate.call('ledger-balance.feature', { accountId: id, token: anaToken }).cents }
    * configure retry = { count: 40, interval: 1000 }

  Scenario: Sin token no hay acceso
    Given url gateway + '/api/ledger/accounts/' + ledgerFromId
    When method get
    Then status 401

  Scenario: Un depósito sube el saldo, y repetirlo con la misma Idempotency-Key no lo duplica
    * def amount = amount()
    * def before = balanceOf(ledgerFromId)
    * def key = java.util.UUID.randomUUID() + ''

    Given url gateway + '/api/ledger/accounts/' + ledgerFromId + '/deposits'
    And header Authorization = anaToken
    And header Idempotency-Key = key
    And request { amount: '#(amount)' }
    When method post
    Then status 201
    * match balanceOf(ledgerFromId) == before + cents(amount)

    # Mismo Idempotency-Key: la misma respuesta (marcada), sin depositar de nuevo
    Given url gateway + '/api/ledger/accounts/' + ledgerFromId + '/deposits'
    And header Authorization = anaToken
    And header Idempotency-Key = key
    And request { amount: '#(amount)' }
    When method post
    Then status 201
    And match responseHeaders['Idempotent-Replayed'][0] == 'true'
    * match balanceOf(ledgerFromId) == before + cents(amount)

  Scenario: Una transferencia mueve el saldo de una cuenta a otra, por el gateway
    * def amount = amount()
    * def fromBefore = balanceOf(ledgerFromId)
    * def toBefore = balanceOf(ledgerToId)

    Given url gateway + '/api/ledger/transfers'
    And header Authorization = anaToken
    And header Idempotency-Key = java.util.UUID.randomUUID() + ''
    And request { fromAccountId: '#(ledgerFromId)', toAccountId: '#(ledgerToId)', amount: '#(amount)' }
    When method post
    Then status 201
    And match response.fromAccountId == ledgerFromId
    And match response.toAccountId == ledgerToId

    # El dinero no se crea ni se pierde: lo que sale de una cuenta es lo que llega a la otra
    * match balanceOf(ledgerFromId) == fromBefore - cents(amount)
    * match balanceOf(ledgerToId) == toBefore + cents(amount)
