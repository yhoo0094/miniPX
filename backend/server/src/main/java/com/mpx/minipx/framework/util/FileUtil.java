package com.mpx.minipx.framework.util;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;

public class FileUtil {

	/**
	 * @메소드명: resolveInside
	 * @작성자: KimSangMin
	 * @생성일: 2026. 12. 29.
	 * @설명: 기준 폴더 안의 파일 경로 생성
	 *        요청 값에 ../ 등이 있어 폴더 밖을 가리키거나 파일이 아니면 IllegalStateException을 던진다.
	 */
	public static Path resolveInside(String basePath, String fileName) {
		Path base = Paths.get(basePath).toAbsolutePath().normalize();
		Path filePath;
		try {
			filePath = base.resolve(fileName).normalize();
		} catch (InvalidPathException e) {
			throw new IllegalStateException("잘못된 파일 경로", e);
		}

		if (!filePath.startsWith(base) || !Files.isRegularFile(filePath)) {
			throw new IllegalStateException("파일 없음");
		}
		return filePath;
	}
}
