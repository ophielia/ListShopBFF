package com.listshop.bff.services.impl


import com.listshop.analytics.AppInfo
import com.listshop.analytics.ClientType
import com.listshop.bff.data.model.UserInfo
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.db.ListInfoEntity
import com.listshop.bff.db.UserInfoEntity
import com.listshop.bff.db.UserPropertiesEntity
import com.listshop.bff.repositories.SessionInfoRepository
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.everySuspend
import dev.mokkery.matcher.capture.Capture
import dev.mokkery.matcher.capture.capture
import dev.mokkery.matcher.capture.get
import dev.mokkery.mock
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import dev.mokkery.matcher.any
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class SessionServiceImplTest {

    val repository = mock<SessionInfoRepository>()

    var service: SessionServiceImpl? = null

    @BeforeTest
    fun setUp() {
        val appInfo = AppInfo( baseUrl = "baseUrl",
         name = "name",
         model = "model",
         os = "os",
         osVersion = "osVersion",
            clientType = ClientType.IOS,
         clientVersion = "clientVersion",
         buildNumber = "buildNumber",
         deviceId = "deviceId" )
        service = SessionServiceImpl(repository, appInfo)
    }

    @Test
    fun dummyTest() {
        val rufus = "rufus"
        assertEquals(rufus,"rufus")
    }

    @Test
    fun testCurrentSessionExistingUser() = runTest {
        var userInfo = dummyUserInfoEntity()
        var listInfo = dummyListInfoEntity()
        var userProperties = dummyUserProperties()
        everySuspend { repository.getUserInfo() } returns userInfo
        everySuspend { repository.getListInfo() } returns listInfo
        everySuspend { repository.getUserProperties() } returns userProperties

        val userSession = service?.currentUserSession()
        assertNotNull(userSession)
        assertEquals(userSession.userName,"test")
        assertEquals(userSession.userToken,"testToken")
        assertEquals(userSession.userLastSeen,"yesterday")
        assertEquals(userSession.userLastSignedIn,"two weeks ago")
        assertEquals(userSession.sessionState, UserSessionState.User)
        assertEquals(userSession.appVersion,"clientVersion")
        assertEquals(userSession.baseUrl,"baseUrl")
    }


    @Test
    fun `when i call setUserToken the token is sent to save`() = runTest {
        var userInfo =  dummyUserInfoEntity()
        var listInfo =  dummyListInfoEntity()
        var userProperties = dummyUserProperties()
        everySuspend { repository.getUserInfo() } returns userInfo
        everySuspend { repository.getListInfo() } returns listInfo
        everySuspend { repository.getUserProperties() } returns userProperties

        val savedUserInfo = Capture.slot<UserInfo>()
        everySuspend {repository.updateUserInfo(capture(savedUserInfo))} returns Unit

        service?.setUserToken("BRAND NEW TOKEN")
        assertNotNull(savedUserInfo.get())
        assertEquals("BRAND NEW TOKEN", savedUserInfo.get().userToken,)
    }

    @Test
    fun `stress test concurrent session updates`() = runTest {
        val userInfo = dummyUserInfoEntity()
        val listInfo = dummyListInfoEntity()
        val userProperties = dummyUserProperties()

        everySuspend { repository.getUserInfo() } returns userInfo
        everySuspend { repository.getListInfo() } returns listInfo
        everySuspend { repository.getUserProperties() } returns userProperties
        everySuspend { repository.updateUserInfo(any()) } returns Unit

        val jobs = List(100) { i ->
            launch {
                service?.setUserName("user $i")
                service?.setUserToken("token $i")
                service?.currentUserSession()
            }
        }
        jobs.forEach { it.join() }
    }

    private fun dummyUserInfoEntity(): UserInfoEntity? {
        var userInfo = UserInfoEntity(     userName = "test",
            userToken = "testToken",
            userLastSeen = "yesterday",
            userInfoCreated = "a month ago",
            userLastSignedIn = "two weeks ago",
            userCreatedOnServer = "a year ago")
        return userInfo
    }

    private fun dummyListInfoEntity(): ListInfoEntity? {
        var userInfo = ListInfoEntity(
            lastInternalUpdate = "",
            lastUpdate = "",
            localListUpdated = "",
            serverListId = "",
            lookupDataLastSynced = "",
            statisticsLastSynced = "",
            localLastSynced = "",
            serverListLastSynced = ""
        )
        return userInfo
    }

    private fun dummyUserProperties(): List<UserPropertiesEntity> {

        return emptyList()
    }


}
