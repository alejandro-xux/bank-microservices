Feature: La actividad de una cuenta por el gateway (E16, BANK-128)
  Todo por /api/activity (StripPrefix=1) con tokens reales de Keycloak, contra el entorno local de infra/start-local.sh
  o el de la CI. La actividad se arma de forma asíncrona: accounts publica en Kafka y activity-service guarda, así que
  la consulta se repite (retry) hasta que aparece la transferencia. El stream en vivo (GET /activity/stream) se prueba
  en el gateway (ActivityRouteIntegrationTest) y en activity-service: Karate no tiene un buen cliente de SSE.
  No borra ni reinicia nada: solo una transferencia pequeña desde la cuenta en soles de Ana

  Background:
    * def anaToken = callonce read('login.feature') { username: 'ana', password: 'ana-local' }
    * def anaToken = anaToken.token
    * def asesorToken = callonce read('login.feature') { username: 'asesor', password: 'asesor-local' }
    * def asesorToken = asesorToken.token

    # La cuenta en soles de Ana, desde su propio token
    Given url gateway + '/api/accounts/me'
    And header Authorization = anaToken
    When method get
    Then status 200
    * def ana = karate.filter(response, function(a) { return a.currency == 'PEN' })[0]

    # La cuenta que recibe, buscada por el asesor (el cliente no puede ver cuentas ajenas)
    Given url gateway + '/api/accounts'
    And param customerId = destinoCustomerId
    And header Authorization = asesorToken
    When method get
    Then status 200
    * def destino = karate.filter(response, function(a) { return a.number == destinoNumber })[0]
    * match destino != null

    * def withTransfer = function(response, id) { return karate.filter(response.items, function(i) { return i.transferId == id }) }
    * configure retry = { count: 40, interval: 1000 }

  Scenario: Sin token no hay acceso, y Ana no ve la actividad de una cuenta ajena
    Given url gateway + '/api/activity'
    And param accountId = ana.id
    When method get
    Then status 401

    # activity le pregunta a accounts con el token de Ana, y accounts dice que no es suya
    Given url gateway + '/api/activity'
    And param accountId = destino.id
    And header Authorization = anaToken
    When method get
    Then status 403
    And match response.title == 'Acceso denegado'

  Scenario: Ana transfiere y la transferencia aparece en su actividad y en la del destino
    * def amount = amount()

    Given url gateway + '/api/transfers'
    And header Authorization = anaToken
    And header Idempotency-Key = java.util.UUID.randomUUID() + ''
    And request { fromAccountId: '#(ana.id)', toAccountNumber: '#(destinoNumber)', amount: '#(amount)' }
    When method post
    Then status 201
    And match response.status == 'COMPLETED'
    * def transferId = response.id

    # Ana, en su cuenta: la salida, la más reciente primero (pasa por Kafka y activity-service: se espera)
    Given url gateway + '/api/activity'
    And param accountId = ana.id
    And header Authorization = anaToken
    And retry until withTransfer(response, transferId).length == 1
    When method get
    Then status 200
    * def line = withTransfer(response, transferId)[0]
    * match line.type == 'TRANSFER_OUT'
    * match line.amount == amount
    * match line.currency == 'PEN'
    * match response.items[0].transferId == transferId

    # El asesor ve la entrada en la cuenta destino
    Given url gateway + '/api/activity'
    And param accountId = destino.id
    And header Authorization = asesorToken
    And retry until withTransfer(response, transferId).length == 1
    When method get
    Then status 200
    * match withTransfer(response, transferId)[0].type == 'TRANSFER_IN'
