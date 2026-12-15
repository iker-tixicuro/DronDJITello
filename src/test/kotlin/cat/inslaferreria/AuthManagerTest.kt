package cat.inslaferreria

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class AuthManagerTest {

    companion object {
        private val fitxerTest = Files.createTempFile(
            "users-test", ".db"
        ).toFile()

        init {
            fitxerTest.deleteOnExit()
            System.setProperty(
                "auth.users.file",
                fitxerTest.absolutePath
            )
        }
    }

    @Test
    fun registrarUsuari() = runBlocking {
        val registrat = AuthManager.registrarUsuari("pilot1", "1234")

        assertTrue(registrat)

        val duplicat = AuthManager.registrarUsuari("pilot1", "5678")

        assertFalse(duplicat)
    }

    @Test
    fun autenticarUsuari() = runBlocking {
        val registrat = AuthManager.registrarUsuari("pilot2", "1234")
        assertTrue(registrat)

        //Comprobamos las credenciales correctas
        val autenticat = AuthManager.autenticarUsuari("pilot2", "1234")
        assertTrue(autenticat)

        //Comprobamos una contraseña incorrecta
        val contrasenyaIncorrecta = AuthManager.autenticarUsuari("pilot2", "5678")
        assertFalse(contrasenyaIncorrecta)

        //Comprobamos un usuario inexistente
        val usuariInexistent = AuthManager.autenticarUsuari("pilotInexistent", "1234")
        assertFalse(usuariInexistent)
    }

    @Test
    fun comprovarSalts() = runBlocking {
        assertTrue(AuthManager.registrarUsuari("pilot3", "1234"))
        assertTrue(AuthManager.registrarUsuari("pilot4", "1234"))

        val linies = fitxerTest.readLines()

        var saltPilot3 = ""
        var hashPilot3 = ""
        var saltPilot4 = ""
        var hashPilot4 = ""

        for (linia in linies) {
            val parts = linia.split(":")

            if (parts.size == 3) {
                if (parts[0] == "pilot3") {
                    saltPilot3 = parts[1]
                    hashPilot3 = parts[2]
                }

                if (parts[0] == "pilot4") {
                    saltPilot4 = parts[1]
                    hashPilot4 = parts[2]
                }
            }
        }
        assertNotEquals(saltPilot3, saltPilot4)
        assertNotEquals(hashPilot3, hashPilot4)
    }

    @Test
    fun validarDades() = runBlocking {
        assertFailsWith<IllegalArgumentException> {
            AuthManager.registrarUsuari("", "1234")
        }

        assertFailsWith<IllegalArgumentException> {
            AuthManager.registrarUsuari("pilot5", "")
        }

        assertFailsWith<IllegalArgumentException> {
            AuthManager.registrarUsuari("   ", "1234")
        }

    }

    @Test
    fun comprovarTokens() {
        val token1 = AuthManager.generarToken()
        val token2 = AuthManager.generarToken()

        assertNotEquals(token1, token2)
    }

    @Test
    fun registreConcurrent() = runBlocking {

        val registre1 = async(Dispatchers.IO) {
            AuthManager.registrarUsuari("pilotConcurrent", "1234")
        }

        val registre2 = async(Dispatchers.IO) {
            AuthManager.registrarUsuari("pilotConcurrent", "5678")
        }

        val resultat1 = registre1.await()
        val resultat2 = registre2.await()

        assertNotEquals(resultat1, resultat2)
    }
}