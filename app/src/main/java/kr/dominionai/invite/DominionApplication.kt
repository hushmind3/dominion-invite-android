package kr.dominionai.invite

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder

/**
 * v494: services.json 의 공식 icon 중 svg(vooy·Hyv 등)가 있어 Coil 에 SvgDecoder 를 등록한다.
 * Coil 2.x 는 Application 이 ImageLoaderFactory 를 구현하면 그 ImageLoader 를 앱 전역 싱글로 쓴다.
 */
class DominionApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(SvgDecoder.Factory()) }
            .crossfade(true)
            .build()
}
