package cat.inslaferreria

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

class RegistreUsuariException(message: String, cause: Throwable? = null) : Exception(message, cause)

object AuthManager {
    private val usersFile = File(
        System.getProperty("auth.users.file", "users.db")
    )
    private val users = mutableMapOf<String, Pair<String, String>>()//Mapa de usuarios: username -> (salt, hash)
    private val usersMutex = Mutex()

    init {
        carregarUsuaris()
    }

    private fun generarSalt(): String {
        val saltBytes = ByteArray(16)
        SecureRandom().nextBytes(saltBytes)
        return Base64.getEncoder().encodeToString(saltBytes)
    }


    private fun calcularHash(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(bytes)
    }

    suspend fun registrarUsuari(username: String, password: String): Boolean {
        var registrat = false
        require(username.isNotBlank()) {
            "El nom d'usuari no pot estar buit"
        }

        require(password.isNotBlank()) {
            "La contrasenya no pot estar buida"
        }

        usersMutex.withLock {
            if (!users.containsKey(username)) {
                val salt = generarSalt()
                val hash = calcularHash(salt + password)
                try {
                    withContext(Dispatchers.IO) {
                        usersFile.appendText("$username:$salt:$hash\n")
                        users[username] = Pair(salt, hash)
                        registrat = true
                    }
                } catch (e: IOException) {
                    throw RegistreUsuariException("No s'ha pogut registrar l'usuari $username", e)
                }

            }
        }
        return registrat
    }

    //Cargar usuariaos del archivo
    private fun carregarUsuaris() {
        if (usersFile.exists()) {
            val linies = usersFile.readLines()

            for (linia in linies) {
                val parts = linia.split(":")

                if (parts.size == 3 && parts[0].isNotBlank() && parts[1].isNotBlank() && parts[2].isNotBlank()) {
                    users[parts[0]] = Pair(parts[1], parts[2])
                }
            }
        }
    }

    //Comprobar que el usuario realmente existe
    suspend fun autenticarUsuari(username: String, password: String): Boolean {
        var autenticat = false
        val credencials: Pair<String, String>? = usersMutex.withLock {
            users[username]
        }
        if (credencials != null) {
            val salt = credencials.first
            val hash = credencials.second

            val hashCalculat = calcularHash(salt + password)
            autenticat = hashCalculat == hash
        }
        return autenticat
    }

    fun generarToken() : String {
        val token = UUID.randomUUID().toString()
        return token
    }
}